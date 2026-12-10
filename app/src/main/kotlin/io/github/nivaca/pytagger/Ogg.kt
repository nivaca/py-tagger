// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Ogg Vorbis y Opus: el sonido va en páginas Ogg, y las etiquetas en el
 * segundo paquete del flujo (los comentarios), que puede ocupar varias
 * páginas. Vorbis tiene además un tercer paquete de cabecera (la
 * configuración del decodificador), que se copia sin cambios.
 *
 * Al escribir, la primera página queda igual y los paquetes de cabecera
 * siguientes se reparten en páginas nuevas. Si cambia el número de páginas,
 * las del audio se numeran otra vez (con su CRC), como pide Ogg; sus datos
 * no cambian. Solo se admite un flujo lógico al principio (no el vídeo ni
 * los flujos mezclados); lo que venga encadenado después se copia tal cual.
 */
package io.github.nivaca.pytagger

import java.security.MessageDigest

/** An Ogg page: where it starts, its header fields, its lacing values and where its data lies. */
class OggPage(val pos: Long, val type: Int, val granule: Long, val serial: Int, val sequence: Int,
              val lacing: IntArray, val dataPos: Long) {
    val dataSize: Int get() = lacing.sum()
    val end: Long get() = dataPos + dataSize

    companion object {
        /** The page at POS, or null if none starts there. */
        fun read(src: Source, pos: Long): OggPage? {
            val h = src.read(pos, 27)
            if (h.size < 27 || Bytes.latin1(h, 0, 4) != "OggS" || h[4].toInt() != 0) return null
            val n = h[26].toInt() and 0xFF
            val lacing = src.read(pos + 27, n)
            if (lacing.size < n) return null
            return OggPage(pos, h[5].toInt() and 0xFF, Bytes.le64(h, 6), Bytes.le32(h, 14).toInt(),
                Bytes.le32(h, 18).toInt(), IntArray(n) { lacing[it].toInt() and 0xFF }, pos + 27 + n)
        }

        // El CRC de Ogg: polinomio 0x04C11DB7, sin reflejar, desde cero
        private val TABLE = IntArray(256) { i ->
            var r = i shl 24
            repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
            r
        }

        fun crc(b: ByteArray): Int {
            var c = 0
            for (x in b) c = (c shl 8) xor TABLE[((c ushr 24) xor (x.toInt() and 0xFF)) and 0xFF]
            return c
        }

        /** A whole page with these fields, its CRC filled in. */
        fun make(type: Int, granule: Long, serial: Int, sequence: Int, lacing: IntArray, data: ByteArray): ByteArray {
            val out = Out().latin1("OggS").byte(0).byte(type)
            out.le32(granule and 0xFFFFFFFFL).le32(granule ushr 32)
            out.le32(serial.toLong() and 0xFFFFFFFFL).le32(sequence.toLong() and 0xFFFFFFFFL).le32(0)
            out.byte(lacing.size)
            for (l in lacing) out.byte(l)
            out.bytes(data)
            val page = out.toByteArray()
            Bytes.le32Bytes(crc(page).toLong() and 0xFFFFFFFFL).copyInto(page, 22)
            return page
        }

        /**
         * PACKETS laid out in pages of stream SERIAL, numbered from SEQUENCE, each packet's last page with
         * granule 0 (header packets), and -1 on a page where none ends.
         */
        fun paginate(packets: List<ByteArray>, serial: Int, sequence: Int): List<ByteArray> {
            val pages = mutableListOf<ByteArray>()
            var seq = sequence
            var lacing = mutableListOf<Int>()
            val data = Out()
            var continued = false
            var ended = false
            fun flush(nextContinued: Boolean) {
                pages += make(if (continued) 1 else 0, if (ended) 0 else -1, serial, seq++, lacing.toIntArray(),
                    data.toByteArray())
                lacing = mutableListOf()
                data.reset()
                continued = nextContinued
                ended = false
            }
            for (packet in packets) {
                var left = packet.size
                var at = 0
                while (true) {
                    // la página llena se cierra; el paquete sigue en la siguiente
                    if (lacing.size == 255) flush(nextContinued = at > 0)
                    val seg = minOf(255, left)
                    lacing += seg
                    data.bytes(packet.copyOfRange(at, at + seg))
                    at += seg
                    left -= seg
                    // un segmento de menos de 255 cierra el paquete (con 0 si su largo es múltiplo de 255)
                    if (seg < 255) { ended = true; break }
                }
            }
            if (lacing.isNotEmpty()) flush(false)
            return pages
        }
    }
}

class OggFile private constructor(
    format: Format,
    override val tag: Tag,
    override val audioStart: Long,
    override val audioEnd: Long,
    private val serial: Int,
    // la primera página, que no cambia, y su número
    private val firstPage: ByteArray,
    private val firstSequence: Int,
    // the number of the first audio page
    override val audioSequence: Int,
    private val vendor: String,
    // Vorbis: the setup packet; Opus: what follows the comments, kept if it is binary data
    private val extra: ByteArray,
    override val info: AudioInfo?,
) : TagFile(format) {
    companion object {
        fun read(src: Source): OggFile {
            val first = OggPage.read(src, 0) ?: throw TagException(TagException.Kind.UNKNOWN, "not an Ogg file")
            if (first.type and 2 == 0) damaged("the first page does not begin a stream")
            val serial = first.serial
            // Los paquetes de cabecera, página a página, hasta tener los que pide el códec
            val packets = mutableListOf<ByteArray>()
            var current = Out()
            var pos = 0L
            var page: OggPage = first
            var wanted = 0
            var format = Format.OGG_VORBIS
            while (true) {
                if (page.serial != serial) unsupported("more than one stream at the start (video or multiplexed audio)")
                val data = Bytes.exact(src, page.dataPos, page.dataSize)
                var at = 0
                for (l in page.lacing) {
                    current.bytes(data.copyOfRange(at, at + l))
                    at += l
                    if (l < 255) {
                        packets += current.toByteArray()
                        current = Out()
                    }
                }
                // El primer paquete dice el códec, y cuántos paquetes de cabecera hay
                if (wanted == 0 && packets.isNotEmpty()) {
                    val id = packets[0]
                    when {
                        id.size >= 7 && id[0].toInt() == 1 && Bytes.latin1(id, 1, 6) == "vorbis" -> { wanted = 3 }
                        id.size >= 8 && Bytes.latin1(id, 0, 8) == "OpusHead" -> { wanted = 2; format = Format.OPUS }
                        else -> unsupported("an Ogg stream that is neither Vorbis nor Opus")
                    }
                }
                pos = page.end
                if (wanted > 0 && packets.size >= wanted) break
                page = OggPage.read(src, pos) ?: damaged("the Ogg headers are cut")
            }
            // el audio empieza en una página nueva
            if (packets.size > wanted || current.size > 0) unsupported("audio on the last header page")
            val comment = packets[1]
            val c: Vorbis.Comments
            val extra: ByteArray
            if (format == Format.OPUS) {
                if (comment.size < 8 || Bytes.latin1(comment, 0, 8) != "OpusTags") damaged("no OpusTags packet")
                c = Vorbis.parse(comment, 8)
                // Lo que sigue a los comentarios se conserva si es binario (primer bit a 1); si no, es relleno
                extra = if (c.end < comment.size && comment[c.end].toInt() and 1 == 1) comment.copyOfRange(c.end, comment.size)
                else ByteArray(0)
            } else {
                if (comment.size < 7 || comment[0].toInt() != 3 || Bytes.latin1(comment, 1, 6) != "vorbis") {
                    damaged("no Vorbis comment packet")
                }
                c = Vorbis.parse(comment, 7)
                extra = packets[2]
            }
            val firstPage = Bytes.exact(src, 0, first.end.toInt())
            val audio = OggPage.read(src, pos)
            val info = info(src, format, packets[0], serial)
            return OggFile(format, c.tag, pos, src.size, serial, firstPage, first.sequence,
                audio?.sequence ?: (page.sequence + 1), c.vendor, extra, info)
        }

        /** Rate, channels and length, from the identification header and the granule of the last page. */
        private fun info(src: Source, format: Format, id: ByteArray, serial: Int): AudioInfo? {
            val channels: Int
            val rate: Int
            var skip = 0
            if (format == Format.OPUS) {
                if (id.size < 16) return null
                channels = id[9].toInt() and 0xFF
                skip = Bytes.le16(id, 10)
                rate = Bytes.le32(id, 12).toInt()
            } else {
                if (id.size < 16) return null
                channels = id[11].toInt() and 0xFF
                rate = Bytes.le32(id, 12).toInt()
            }
            val granule = lastGranule(src, serial)
            // Opus cuenta siempre a 48 kHz, aunque diga la frecuencia de la grabación original
            val clock = if (format == Format.OPUS) 48000 else rate
            val seconds = if (granule > 0 && clock > 0) (granule - skip).toDouble() / clock else 0.0
            val kbps = if (seconds > 0) (src.size * 8 / seconds / 1000).toInt() else 0
            return AudioInfo(rate, channels, kbps, seconds)
        }

        // La posición de la última página del flujo, buscada desde el final
        private fun lastGranule(src: Source, serial: Int): Long {
            val n = minOf(src.size, 65536L + 65307).toInt()
            val tail = src.read(src.size - n, n)
            var i = tail.size - 27
            while (i >= 0) {
                if (tail[i] == 'O'.code.toByte() && Bytes.latin1(tail, i, 4) == "OggS" &&
                    Bytes.le32(tail, i + 14).toInt() == serial) return Bytes.le64(tail, i + 6)
                i--
            }
            return 0
        }
    }

    override fun build(src: Source, tag: Tag, options: Options): Rebuild {
        val comments = Vorbis.write(vendor, tag, pictures = true)
        // Opus guarda lo que sigue a los comentarios si es binario: entonces no hay relleno posible
        val paddable = format == Format.OGG_VORBIS || extra.isEmpty()
        fun packets(pad: Int): List<ByteArray> = if (format == Format.OPUS) {
            listOf(Out().latin1("OpusTags").bytes(comments).bytes(extra).zeros(pad).toByteArray())
        } else {
            // (el bit de cierre que pide Vorbis, y el relleno detrás, que los decodificadores no leen)
            listOf(Out().byte(3).latin1("vorbis").bytes(comments).byte(1).zeros(pad).toByteArray(), extra)
        }
        val oldPages = audioSequence - firstSequence - 1
        val pad = if (paddable) fit(packets(0).map { it.size }, oldPages) ?: options.padding else 0
        val pages = OggPage.paginate(packets(pad), serial, firstSequence + 1)
        val head = Out().bytes(firstPage)
        for (p in pages) head.bytes(p)
        return Rebuild(head.toByteArray(), ByteArray(0), Renumber(serial, firstSequence + 1 + pages.size))
    }

    /**
     * The padding that makes header packets of SIZES (the first one padded) fill the old head exactly, in
     * PAGES pages, so that nothing after it moves; null if none does.
     */
    private fun fit(sizes: List<Int>, pages: Int): Int? {
        // Tamaño de la cabeza: la primera página, 27 bytes por página, un byte por segmento y los datos
        fun layout(pad: Int): Pair<Long, Int> {
            var segments = 0
            var count = 0
            var used = 0
            for ((i, size) in sizes.withIndex()) {
                val n = (size + if (i == 0) pad else 0) / 255 + 1
                segments += n
                // páginas de hasta 255 segmentos, seguidas
                used += n
                while (used > 255) { count++; used -= 255 }
            }
            if (used > 0) count++
            val data = sizes.sum().toLong() + pad
            return (firstPage.size + 27L * count + segments + data) to count
        }
        val room = audioStart - layout(0).first
        if (room < 0) return null
        var pad = room.toInt()
        while (pad >= 0 && pad >= room - 70000) {
            val (size, count) = layout(pad)
            if (size == audioStart && count == pages) return pad
            pad--
        }
        return null
    }

    /** The audio as Ogg keeps it whatever the numbering: of each page of the stream, its type, granule, lacing
     * and data; other streams' pages whole. */
    override fun audioDigest(src: Source): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var pos = audioStart
        while (pos < audioEnd) {
            val page = OggPage.read(src, pos) ?: run {
                // lo que no es una página (basura al final) cuenta tal cual
                md.update(Bytes.digest(src, pos, audioEnd))
                return md.digest()
            }
            if (page.serial == serial) {
                md.update(page.type.toByte())
                md.update(Bytes.le32Bytes(page.granule))
                md.update(Bytes.le32Bytes(page.granule ushr 32))
                md.update(ByteArray(page.lacing.size) { page.lacing[it].toByte() })
                md.update(src.read(page.dataPos, page.dataSize))
            } else {
                md.update(src.read(page.pos, (page.end - page.pos).toInt()))
            }
            pos = page.end
        }
        return md.digest()
    }

    override val version: String get() = format.label + " · Vorbis comments"
}
