// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los archivos FLAC: «fLaC», los bloques de metadatos y luego el audio.
 * Las etiquetas van en el bloque VORBIS_COMMENT y las imágenes en bloques
 * PICTURE; los demás bloques (STREAMINFO, la tabla de búsqueda, la hoja de
 * pistas, los de otras aplicaciones) se copian tal cual, en su orden. Un
 * bloque PADDING al final deja sitio para que la próxima edición no tenga
 * que mover el audio.
 *
 * Si el archivo empieza con una etiqueta ID3v2 (no es lo correcto, pero
 * hay programas que la ponen), se conserva delante, sin tocarla.
 */
package io.github.nivaca.pytagger

class FlacFile private constructor(
    override val tag: Tag,
    override val audioStart: Long,
    override val audioEnd: Long,
    private val prefix: ByteArray,
    // the blocks kept as they are: (type, body), STREAMINFO first
    private val kept: List<Pair<Int, ByteArray>>,
    private val vendor: String,
    override val info: AudioInfo?,
) : TagFile(Format.FLAC) {
    companion object {
        private const val STREAMINFO = 0
        private const val PADDING = 1
        private const val VORBIS_COMMENT = 4
        private const val PICTURE = 6
        // el mayor bloque que cabe en los 24 bits de su tamaño
        private const val MAX_BLOCK = (1 shl 24) - 1

        fun read(src: Source): FlacFile {
            // Una etiqueta ID3v2 delante, si la hay
            val first = src.read(0, 10)
            val skip = Id3.header(first)?.second ?: 0
            if (Bytes.latin1(Bytes.exact(src, skip.toLong(), 4), 0, 4) != "fLaC") {
                throw TagException(TagException.Kind.UNKNOWN, "not a FLAC file")
            }
            val prefix = src.read(0, skip)
            var pos = skip + 4L
            val kept = mutableListOf<Pair<Int, ByteArray>>()
            var tag = Tag()
            var vendor = "py-tagger"
            val pictures = mutableListOf<Picture>()
            var info: AudioInfo? = null
            while (true) {
                val h = Bytes.exact(src, pos, 4)
                val last = h[0].toInt() and 0x80 != 0
                val type = h[0].toInt() and 0x7F
                val len = Bytes.be24(h, 1)
                val body = Bytes.exact(src, pos + 4, len)
                when (type) {
                    VORBIS_COMMENT -> {
                        val c = Vorbis.parse(body, 0)
                        vendor = c.vendor
                        // (una imagen guardada como comentario, como en Ogg, pasa a ser un bloque)
                        tag = Tag(tag.items + c.tag.items)
                        pictures += c.tag.pictures
                    }
                    PICTURE -> pictures += Vorbis.picture(body)
                    PADDING -> {}
                    127 -> damaged("invalid metadata block")
                    else -> {
                        if (type == STREAMINFO) info = streamInfo(body, src.size)
                        kept += type to body
                    }
                }
                pos += 4 + len
                if (last) break
            }
            if (kept.firstOrNull()?.first != STREAMINFO) damaged("no STREAMINFO block")
            return FlacFile(tag.copy(pictures = pictures), pos, src.size, prefix, kept, vendor, info)
        }

        // STREAMINFO: tras los tamaños de bloque y de cuadro, 20 bits de frecuencia, 3 de canales,
        // 5 de bits por muestra y 36 de muestras
        private fun streamInfo(b: ByteArray, size: Long): AudioInfo? {
            if (b.size < 18) return null
            val x = Bytes.be64(b, 10)
            val rate = (x ushr 44).toInt()
            val channels = ((x ushr 41) and 7).toInt() + 1
            val bits = ((x ushr 36) and 31).toInt() + 1
            val samples = x and 0xFFFFFFFFFL
            val seconds = if (rate > 0) samples.toDouble() / rate else 0.0
            val kbps = if (seconds > 0) (size * 8 / seconds / 1000).toInt() else 0
            return AudioInfo(rate, channels, kbps, seconds, bits)
        }
    }

    override fun build(src: Source, tag: Tag, options: Options): Rebuild {
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        blocks += kept
        blocks += VORBIS_COMMENT to Vorbis.write(vendor, tag, pictures = false)
        for (p in tag.pictures) blocks += PICTURE to Vorbis.picture(p)
        for ((_, body) in blocks) if (body.size > MAX_BLOCK) {
            throw TagException(TagException.Kind.TOO_BIG, "a metadata block of ${body.size} bytes")
        }
        val bare = prefix.size + 4 + blocks.sumOf { 4 + it.second.size }
        // El relleno: lo que falte para el tamaño de antes, si cabe un bloque; si no, el de los ajustes
        val room = audioStart - bare
        val padding = when {
            room == 0L -> -1
            room >= 4 && room - 4 <= MAX_BLOCK -> (room - 4).toInt()
            else -> options.padding
        }
        if (padding >= 0) blocks += PADDING to ByteArray(padding)
        val out = Out().bytes(prefix).latin1("fLaC")
        for ((i, block) in blocks.withIndex()) {
            val last = if (i == blocks.size - 1) 0x80 else 0
            out.byte(last or block.first).be24(block.second.size).bytes(block.second)
        }
        return Rebuild(out.toByteArray(), ByteArray(0))
    }

    override val version: String get() = "FLAC · Vorbis comments"
}
