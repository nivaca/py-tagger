// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los archivos MP4 (M4A, AAC, ALAC): una sucesión de átomos. Las etiquetas
 * van en moov > udta > meta > ilst, cada una en un átomo con su nombre
 * («©nam», «trkn», «covr», o «----» con un nombre libre) y uno o más
 * átomos «data» con el valor y su tipo.
 *
 * El audio es el átomo mdat, que no se toca. Si moov va antes que mdat y
 * cambia de tamaño, el audio se desplaza y las tablas de posiciones de
 * cada pista (stco, co64) se corrigen. Para no tener que hacerlo cada vez,
 * un átomo «free» tras ilst deja sitio: si lo nuevo cabe, moov conserva su
 * tamaño y solo se escribe la etiqueta.
 */
package io.github.nivaca.pytagger

/** An atom inside a byte array: its type, where it starts, the size of its header and its whole size. */
class Atom(val type: String, val start: Int, val header: Int, val size: Int) {
    val content: Int get() = start + header
    val end: Int get() = start + size
}

object Mp4 {
    // Los tipos de los átomos data
    const val IMPLICIT = 0
    const val UTF8 = 1
    const val UTF16 = 2
    const val JPEG = 13
    const val PNG = 14
    const val SIGNED = 21
    const val UNSIGNED = 22
    const val BMP = 27

    /** The atoms of B between FROM and TO. */
    fun children(b: ByteArray, from: Int, to: Int): List<Atom> {
        val out = mutableListOf<Atom>()
        var p = from
        while (p + 8 <= to) {
            var size = Bytes.be32(b, p)
            var header = 8
            if (size == 1L) {
                if (p + 16 > to) damaged("an atom is cut")
                size = Bytes.be64(b, p + 8)
                header = 16
            } else if (size == 0L) size = (to - p).toLong()
            if (size < header || p + size > to) damaged("an atom runs past its container")
            out += Atom(Bytes.latin1(b, p + 4, 4), p, header, size.toInt())
            p += size.toInt()
        }
        return out
    }

    /** An atom of TYPE holding CONTENT. */
    fun atom(type: String, vararg content: ByteArray): ByteArray {
        val size = 8L + content.sumOf { it.size.toLong() }
        val out = Out().be32(size).latin1(type)
        for (c in content) out.bytes(c)
        return out.toByteArray()
    }

    /** Where the children of a meta atom begin: after its version and flags, unless (as in some QuickTime files)
     * it has none. */
    fun metaChildren(b: ByteArray, meta: Atom): Int =
        if (meta.size >= 16 && Bytes.latin1(b, meta.content + 4, 4) == "hdlr") meta.content else meta.content + 4

    /** The items of an ilst atom. */
    fun parseIlst(b: ByteArray, ilst: Atom): Tag {
        val items = mutableListOf<Item>()
        val pictures = mutableListOf<Picture>()
        val opaque = mutableListOf<Opaque>()
        for (item in children(b, ilst.content, ilst.end)) {
            val whole = b.copyOfRange(item.start, item.end)
            var key = item.type
            val parts = try { children(b, item.content, item.end) } catch (_: TagException) { null }
            if (parts == null) { opaque += Opaque(key, whole); continue }
            if (key == "----") {
                // nombre libre: «----:com.apple.iTunes:MOOD»
                val mean = parts.firstOrNull { it.type == "mean" }
                val name = parts.firstOrNull { it.type == "name" }
                if (mean == null || name == null) { opaque += Opaque(key, whole); continue }
                key = "----:" + String(b, mean.content + 4, mean.end - mean.content - 4, Charsets.UTF_8) + ":" +
                    String(b, name.content + 4, name.end - name.content - 4, Charsets.UTF_8)
            }
            val datas = parts.filter { it.type == "data" }
            val found = mutableListOf<Item>()
            val pics = mutableListOf<Picture>()
            var understood = datas.isNotEmpty()
            for (d in datas) {
                if (d.size < 16) { understood = false; break }
                val type = Bytes.be24(b, d.content + 1)
                val from = d.content + 8
                val payload = b.copyOfRange(from, d.end)
                when {
                    key == "covr" -> pics += Picture(Picture.FRONT_COVER, when (type) {
                        JPEG -> "image/jpeg"; PNG -> "image/png"; BMP -> "image/bmp"; else -> Picture.sniff(payload)
                    }, "", payload)
                    type == UTF8 -> found += Item(key, String(payload, Charsets.UTF_8))
                    type == UTF16 -> found += Item(key, String(payload, Charsets.UTF_16BE))
                    (key == "trkn" || key == "disk") && payload.size >= 6 -> {
                        val n = Bytes.be16(payload, 2)
                        val total = Bytes.be16(payload, 4)
                        found += Item(key, if (total > 0) "$n/$total" else "$n")
                    }
                    key == "gnre" && payload.size == 2 -> {
                        // el género de ID3v1, contado desde 1, pasa a ser un nombre
                        val name = Genres.name(Bytes.be16(payload, 0) - 1)
                        if (name == null) understood = false else found += Item("©gen", name)
                    }
                    (type == SIGNED || type == UNSIGNED || (type == IMPLICIT && key == "tmpo")) &&
                        payload.size in listOf(1, 2, 4, 8) -> {
                        var v = 0L
                        for (x in payload) v = (v shl 8) or (x.toLong() and 0xFF)
                        // con signo, se extiende el bit alto
                        if (type == SIGNED && payload.size < 8) {
                            val bits = payload.size * 8
                            if (v and (1L shl (bits - 1)) != 0L) v -= 1L shl bits
                        }
                        found += Item(key, v.toString(), (type shl 8) or payload.size)
                    }
                    else -> understood = false
                }
                if (!understood) break
            }
            if (!understood) { opaque += Opaque(item.type, whole); continue }
            items += found
            pictures += pics
        }
        return Tag(items, pictures, opaque)
    }

    /** The ilst atom of TAG. */
    fun writeIlst(tag: Tag): ByteArray {
        val out = Out()
        val groups = LinkedHashMap<String, MutableList<Item>>()
        for (it in tag.items) if (it.value.isNotEmpty()) groups.getOrPut(it.key) { mutableListOf() } += it
        for ((key, items) in groups) {
            val name = if (key.startsWith("----:")) "----" else key
            // (una clave que no son cuatro bytes no se puede escribir)
            if (name.length != 4 || name.any { it.code > 255 }) continue
            val datas = items.mapNotNull { data(key, it) }
            if (datas.isEmpty()) continue
            if (name == "----") {
                val mean = key.removePrefix("----:").substringBefore(':')
                val free = key.removePrefix("----:").substringAfter(':', "")
                out.bytes(atom("----", atom("mean", ByteArray(4), mean.toByteArray(Charsets.UTF_8)),
                    atom("name", ByteArray(4), free.toByteArray(Charsets.UTF_8)), *datas.toTypedArray()))
            } else out.bytes(atom(name, *datas.toTypedArray()))
        }
        if (tag.pictures.isNotEmpty()) {
            out.bytes(atom("covr", *tag.pictures.map { p ->
                val type = when (p.mime) { "image/jpeg" -> JPEG; "image/png" -> PNG; "image/bmp" -> BMP; else -> IMPLICIT }
                atom("data", Bytes.be32Bytes(type.toLong()), ByteArray(4), p.data)
            }.toTypedArray()))
        }
        for (o in tag.opaque) out.bytes(o.data)
        return atom("ilst", out.toByteArray())
    }

    /** The data atom of ITEM, or null if its value does not fit the item (a number that is not one). */
    private fun data(key: String, item: Item): ByteArray? {
        fun data(type: Int, payload: ByteArray) = atom("data", Bytes.be32Bytes(type.toLong()), ByteArray(4), payload)
        if (key == "trkn" || key == "disk") {
            val n = item.value.substringBefore('/').trim().toIntOrNull() ?: return null
            val total = item.value.substringAfter('/', "").trim().toIntOrNull() ?: 0
            val out = Out().be16(0).be16(n.coerceIn(0, 65535)).be16(total.coerceIn(0, 65535))
            // trkn lleva dos bytes más que disk
            if (key == "trkn") out.be16(0)
            return data(IMPLICIT, out.toByteArray())
        }
        if (item.hint > 0 || key == "tmpo") {
            val type = if (item.hint > 0) item.hint shr 8 else SIGNED
            val width = if (item.hint > 0) item.hint and 0xFF else 2
            val v = item.value.trim().toLongOrNull() ?: return null
            val bytes = ByteArray(width) { i -> (v shr (8 * (width - 1 - i))).toByte() }
            return data(type, bytes)
        }
        return data(UTF8, item.value.toByteArray(Charsets.UTF_8))
    }

    /** The positions of the samples in the moov atom B moved by DELTA (stco and co64 of every track). */
    fun shiftOffsets(b: ByteArray, from: Int, to: Int, delta: Long) {
        for (a in children(b, from, to)) {
            when (a.type) {
                "trak", "mdia", "minf", "stbl" -> shiftOffsets(b, a.content, a.end, delta)
                "stco" -> {
                    val n = Bytes.be32(b, a.content + 4).toInt()
                    for (i in 0 until n) {
                        val at = a.content + 8 + 4 * i
                        val v = Bytes.be32(b, at) + delta
                        if (v < 0 || v > 0xFFFFFFFFL) throw TagException(TagException.Kind.TOO_BIG, "stco overflow")
                        Bytes.be32Bytes(v).copyInto(b, at)
                    }
                }
                "co64" -> {
                    val n = Bytes.be32(b, a.content + 4).toInt()
                    for (i in 0 until n) {
                        val at = a.content + 8 + 8 * i
                        Bytes.be64Bytes(Bytes.be64(b, at) + delta).copyInto(b, at)
                    }
                }
            }
        }
    }

    // El hdlr que pide iTunes en meta: «mdir» de «appl»
    val HDLR: ByteArray = atom("hdlr", ByteArray(8), "mdirappl".toByteArray(Charsets.ISO_8859_1), ByteArray(9))
}

class Mp4File private constructor(
    override val tag: Tag,
    override val audioStart: Long,
    override val audioEnd: Long,
    // top-level atoms: (type, start, size)
    private val top: List<Triple<String, Long, Long>>,
    private val moov: ByteArray,
    private val moovStart: Long,
    override val info: AudioInfo?,
    private val codec: String,
) : TagFile(Format.MP4) {
    companion object {
        fun read(src: Source): Mp4File {
            val top = mutableListOf<Triple<String, Long, Long>>()
            var pos = 0L
            while (pos + 8 <= src.size) {
                val h = Bytes.exact(src, pos, 8)
                var size = Bytes.be32(h, 0)
                val type = Bytes.latin1(h, 4, 4)
                if (top.isEmpty() && type != "ftyp" && type != "moov" && type != "free" && type != "skip" &&
                    type != "wide" && type != "mdat") throw TagException(TagException.Kind.UNKNOWN, "not an MP4 file")
                if (size == 1L) size = Bytes.be64(Bytes.exact(src, pos + 8, 8), 0)
                else if (size == 0L) size = src.size - pos
                if (size < 8 || pos + size > src.size) damaged("the atom $type runs past the end of the file")
                top += Triple(type, pos, size)
                pos += size
            }
            if (top.any { it.first == "moof" }) unsupported("fragmented MP4")
            val moovs = top.filter { it.first == "moov" }
            if (moovs.size != 1) damaged("${moovs.size} moov atoms")
            val mdats = top.filter { it.first == "mdat" }
            if (mdats.isEmpty()) damaged("no mdat atom")
            val (_, moovStart, moovSize) = moovs[0]
            val audioStart = mdats.first().second
            val audioEnd = mdats.last().second + mdats.last().third
            // moov entre dos mdat: no hay una cabeza y una cola claras
            if (moovStart in audioStart until audioEnd) unsupported("moov between mdat atoms")
            if (moovSize > Int.MAX_VALUE / 2) throw TagException(TagException.Kind.TOO_BIG, "moov of $moovSize bytes")
            val moov = Bytes.exact(src, moovStart, moovSize.toInt())
            val root = Mp4.children(moov, 0, moov.size).first()
            val ilst = find(moov, root, listOf("udta", "meta", "ilst"))
            val tag = if (ilst != null) Mp4.parseIlst(moov, ilst) else Tag()
            val (info, codec) = info(moov, root, audioEnd - audioStart)
            return Mp4File(tag, audioStart, audioEnd, top, moov, moovStart, info, codec)
        }

        /** The atom at PATH under PARENT, or null. */
        private fun find(b: ByteArray, parent: Atom, path: List<String>): Atom? {
            var at = parent
            for (name in path) {
                val from = if (at.type == "meta") Mp4.metaChildren(b, at) else at.content
                at = Mp4.children(b, from, at.end).firstOrNull { it.type == name } ?: return null
            }
            return at
        }

        // La duración (mvhd) y el formato de la primera pista de sonido (stsd)
        private fun info(b: ByteArray, root: Atom, bytes: Long): Pair<AudioInfo?, String> {
            val mvhd = find(b, root, listOf("mvhd")) ?: return null to ""
            val v1 = b[mvhd.content].toInt() == 1
            val scale = Bytes.be32(b, mvhd.content + if (v1) 20 else 12)
            val duration = if (v1) Bytes.be64(b, mvhd.content + 24) else Bytes.be32(b, mvhd.content + 16)
            val seconds = if (scale > 0) duration.toDouble() / scale else 0.0
            var rate = 0
            var channels = 0
            var codec = ""
            for (trak in Mp4.children(b, root.content, root.end).filter { it.type == "trak" }) {
                val stsd = find(b, trak, listOf("mdia", "minf", "stbl", "stsd")) ?: continue
                if (stsd.size < 16 + 36) continue
                val entry = stsd.content + 8
                val kind = Bytes.latin1(b, entry + 4, 4)
                if (kind != "mp4a" && kind != "alac" && kind != "ac-3" && kind != "ec-3" && kind != "Opus" && kind != "fLaC") continue
                channels = Bytes.be16(b, entry + 24)
                rate = Bytes.be16(b, entry + 32)
                codec = when (kind) { "mp4a" -> "AAC"; "alac" -> "ALAC"; "fLaC" -> "FLAC"; else -> kind.uppercase() }
                break
            }
            val kbps = if (seconds > 0) (bytes * 8 / seconds / 1000).toInt() else 0
            return AudioInfo(rate, channels, kbps, seconds) to codec
        }
    }

    override val version: String get() = "MP4" + (if (codec.isNotEmpty()) " · $codec" else "") + " · iTunes"

    override fun build(src: Source, tag: Tag, options: Options): Rebuild {
        val newMoov = rebuildMoov(tag, options.padding)
        val before = moovStart < audioStart
        // Head and tail: the top-level atoms, with the new moov in its place
        fun join(parts: List<Triple<String, Long, Long>>): ByteArray {
            val out = Out()
            for ((type, start, size) in parts) {
                out.bytes(if (type == "moov") newMoov else Bytes.exact(src, start, size.toInt()))
            }
            return out.toByteArray()
        }
        val headAtoms = top.filter { it.second < audioStart }
        val tailAtoms = top.filter { it.second >= audioEnd }
        if (before) {
            // El audio se mueve lo que cambie la cabeza: las pistas lo tienen que saber
            val delta = newMoov.size.toLong() - moov.size
            if (delta != 0L) {
                val root = Mp4.children(newMoov, 0, newMoov.size).first()
                Mp4.shiftOffsets(newMoov, root.content, root.end, delta)
            }
        }
        return Rebuild(join(headAtoms), join(tailAtoms))
    }

    /** moov with the ilst of TAG; a free atom after ilst keeps the size of moov when it can. */
    private fun rebuildMoov(tag: Tag, padding: Int): ByteArray {
        val ilst = Mp4.writeIlst(tag)
        val root = Mp4.children(moov, 0, moov.size).first()
        val udta = Mp4.children(moov, root.content, root.end).firstOrNull { it.type == "udta" }
        val meta = udta?.let { u -> Mp4.children(moov, u.content, u.end).firstOrNull { it.type == "meta" } }
        // Lo nuevo con relleno, para cuando hay que crear la etiqueta
        fun fresh() = Mp4.atom("meta", ByteArray(4), Mp4.HDLR, ilst, Mp4.atom("free", ByteArray(padding)))
        // Grows the headers of the atoms around [a] (chain, outermost first) by DELTA
        fun grow(b: ByteArray, chain: List<Atom>, delta: Int): ByteArray {
            for (a in chain) {
                if (a.header == 16) Bytes.be64Bytes(a.size.toLong() + delta).copyInto(b, a.start + 8)
                else Bytes.be32Bytes(a.size.toLong() + delta).copyInto(b, a.start)
            }
            return b
        }
        if (udta == null) {
            val add = Mp4.atom("udta", fresh())
            return grow(moov.copyOfRange(0, root.end) + add + moov.copyOfRange(root.end, moov.size), listOf(root), add.size)
        }
        if (meta == null) {
            val add = fresh()
            val b = moov.copyOfRange(0, udta.end) + add + moov.copyOfRange(udta.end, moov.size)
            return grow(b, listOf(root, udta), add.size)
        }
        val kids = Mp4.children(moov, Mp4.metaChildren(moov, meta), meta.end)
        val old = kids.indexOfFirst { it.type == "ilst" }
        if (old < 0) {
            val add = ilst + Mp4.atom("free", ByteArray(padding))
            val b = moov.copyOfRange(0, meta.end) + add + moov.copyOfRange(meta.end, moov.size)
            return grow(b, listOf(root, udta, meta), add.size)
        }
        val oldIlst = kids[old]
        // el free que sigue a ilst, si lo hay, es el sitio que se puede usar
        val free = kids.getOrNull(old + 1)?.takeIf { it.type == "free" && it.header == 8 }
        val room = oldIlst.size + (free?.size ?: 0)
        val end = free?.end ?: oldIlst.end
        val replacement = when {
            ilst.size == room -> ilst
            ilst.size + 8 <= room -> ilst + Mp4.atom("free", ByteArray(room - ilst.size - 8))
            else -> ilst + Mp4.atom("free", ByteArray(padding))
        }
        val b = moov.copyOfRange(0, oldIlst.start) + replacement + moov.copyOfRange(end, moov.size)
        return grow(b, listOf(root, udta, meta), replacement.size - room)
    }
}
