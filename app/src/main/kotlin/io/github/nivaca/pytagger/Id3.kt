// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * ID3v2 (versiones 2.2, 2.3 y 2.4) e ID3v1, las etiquetas de los MP3.
 *
 * Al leer, todo se lleva a los nombres de ID3v2.4: los marcos de 2.2
 * («TT2») pasan a los de cuatro letras, y la fecha de 2.3, repartida en
 * TYER, TDAT y TIME, pasa a un solo TDRC. Al escribir se hace lo inverso
 * para 2.3. Los marcos de texto, URL, comentarios, letras e imágenes se
 * entienden; el resto se guarda tal cual (Opaque), sin compresión.
 *
 * Las claves: «TIT2», «TXXX:descripción», «WXXX:descripción», «WOAR»,
 * «COMM:descripción:idioma» y «USLT:descripción:idioma», como en mutagen.
 */
package io.github.nivaca.pytagger

import java.util.zip.Inflater

object Id3 {
    /** Version 2.2 frame names and their four-letter ones. Those not here are dropped (they cannot be written). */
    private val V22 = mapOf(
        "BUF" to "RBUF", "CNT" to "PCNT", "COM" to "COMM", "CRA" to "AENC", "ETC" to "ETCO", "GEO" to "GEOB",
        "IPL" to "IPLS", "MCI" to "MCDI", "MLL" to "MLLT", "PIC" to "APIC", "POP" to "POPM", "REV" to "RVRB",
        "SLT" to "SYLT", "STC" to "SYTC", "TAL" to "TALB", "TBP" to "TBPM", "TCM" to "TCOM", "TCO" to "TCON",
        "TCP" to "TCMP", "TCR" to "TCOP", "TDA" to "TDAT", "TDY" to "TDLY", "TEN" to "TENC", "TFT" to "TFLT",
        "TIM" to "TIME", "TKE" to "TKEY", "TLA" to "TLAN", "TLE" to "TLEN", "TMT" to "TMED", "TOA" to "TOPE",
        "TOF" to "TOFN", "TOL" to "TOLY", "TOR" to "TORY", "TOT" to "TOAL", "TP1" to "TPE1", "TP2" to "TPE2",
        "TP3" to "TPE3", "TP4" to "TPE4", "TPA" to "TPOS", "TPB" to "TPUB", "TRC" to "TSRC", "TRD" to "TRDA",
        "TRK" to "TRCK", "TS2" to "TSO2", "TSA" to "TSOA", "TSC" to "TSOC", "TSI" to "TSIZ", "TSP" to "TSOP",
        "TSS" to "TSSE", "TST" to "TSOT", "TT1" to "TIT1", "TT2" to "TIT2", "TT3" to "TIT3", "TXT" to "TEXT",
        "TXX" to "TXXX", "TYE" to "TYER", "UFI" to "UFID", "ULT" to "USLT", "WAF" to "WOAF", "WAR" to "WOAR",
        "WAS" to "WOAS", "WCM" to "WCOM", "WCP" to "WCOP", "WPB" to "WPUB", "WXX" to "WXXX", "RVA" to "RVAD",
        "EQU" to "EQUA",
    )

    // Marcos de 2.3 que 2.4 ya no tiene, y que no pasan a otro
    private val DROPPED_IN_24 = setOf("TRDA", "TSIZ")

    /** What the start of a file says: the version (2, 3 or 4) and the whole size of the tag, or null. */
    fun header(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 10 || Bytes.latin1(b, 0, 3) != "ID3") return null
        val major = b[3].toInt()
        if (major !in 2..4 || b[4].toInt() == 0xFF) return null
        for (i in 6..9) if (b[i].toInt() and 0x80 != 0) return null
        val footer = major == 4 && b[5].toInt() and 0x10 != 0
        return major to (10 + Bytes.syncsafe(b, 6) + if (footer) 10 else 0)
    }

    /** The tag at the start of B (the whole tag, header included): its items, pictures and frames kept as they
     * are. ENCRYPTED is set when a frame is encrypted (the file can then be read, not written). */
    class Parsed(val tag: Tag, val version: Int, val encrypted: Boolean)

    fun parse(whole: ByteArray): Parsed {
        val major = whole[3].toInt()
        val flags = whole[5].toInt()
        val size = Bytes.syncsafe(whole, 6)
        if (whole.size < 10 + size) damaged("the ID3v2 tag says $size bytes, the file has fewer")
        var body = whole.copyOfRange(10, 10 + size)
        // 2.2 y 2.3: la desincronización es de toda la etiqueta
        if (major < 4 && flags and 0x80 != 0) body = resync(body)
        var pos = 0
        if (flags and 0x40 != 0 && major >= 3) {
            // the extended header: 2.3 counts its size without these 4 bytes; 2.4 with them, syncsafe
            pos = if (major == 3) 4 + Bytes.be32(body, 0).toInt() else Bytes.syncsafe(body, 0)
            if (pos < 0 || pos > body.size) damaged("bad extended header")
        }
        val frames = frames(body, pos, major, true) ?: frames(body, pos, major, false)
            ?: damaged("the frames of the ID3v2 tag do not add up")
        return build(frames, major, flags and 0x80 != 0)
    }

    private class Frame(val id: String, val flags: Int, val body: ByteArray)

    /**
     * The frames of BODY from POS. In 2.4, SYNCSAFE says how the sizes are read: some programs wrote them as
     * plain integers, so when the syncsafe reading does not add up, the other one is tried. Null if the frames
     * run past the end.
     */
    private fun frames(body: ByteArray, start: Int, major: Int, syncsafe: Boolean): List<Frame>? {
        val out = mutableListOf<Frame>()
        val headerSize = if (major == 2) 6 else 10
        val idSize = if (major == 2) 3 else 4
        var pos = start
        while (pos + headerSize <= body.size) {
            // El relleno: ceros hasta el final
            if (body[pos].toInt() == 0) break
            val id = Bytes.latin1(body, pos, idSize)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) return if (out.isEmpty() && pos == start) null else out
            val size = when {
                major == 2 -> Bytes.be24(body, pos + 3)
                major == 4 && syncsafe -> {
                    if ((0..3).any { body[pos + 4 + it].toInt() and 0x80 != 0 }) return null
                    Bytes.syncsafe(body, pos + 4)
                }
                else -> Bytes.be32(body, pos + 4).toInt()
            }
            val flags = if (major == 2) 0 else Bytes.be16(body, pos + 8)
            pos += headerSize
            if (size < 0 || pos + size > body.size) return null
            out += Frame(id, flags, body.copyOfRange(pos, pos + size))
            pos += size
        }
        // (con tamaños mal leídos, lo siguiente no parece un marco)
        if (major == 4 && syncsafe && pos < body.size && body[pos].toInt() != 0) return null
        return out
    }

    /** ID3 unsynchronisation undone: every FF 00 back to FF. */
    fun resync(b: ByteArray): ByteArray {
        val out = Out()
        var i = 0
        while (i < b.size) {
            out.byte(b[i].toInt() and 0xFF)
            if (b[i] == 0xFF.toByte() && i + 1 < b.size && b[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    private fun build(frames: List<Frame>, major: Int, wholeUnsync: Boolean): Parsed {
        val items = mutableListOf<Item>()
        val pictures = mutableListOf<Picture>()
        val opaque = mutableListOf<Opaque>()
        var encrypted = false
        // the date of 2.3, in three frames, put together at the end
        var year = ""; var ddmm = ""; var hhmm = ""
        for (f in frames) {
            val id = if (major == 2) V22[f.id] ?: continue else f.id
            var body = f.body
            if (major == 3) {
                // 2.3: compresión (0x80, con el tamaño antes), cifrado (0x40), grupo (0x20)
                if (f.flags and 0x40 != 0) { encrypted = true; continue }
                var skip = 0
                if (f.flags and 0x80 != 0) skip += 4
                if (f.flags and 0x20 != 0) skip += 1
                if (skip > body.size) continue
                body = body.copyOfRange(skip, body.size)
                if (f.flags and 0x80 != 0) body = inflate(body) ?: continue
            } else if (major == 4) {
                // 2.4: grupo (0x40), compresión (0x08), cifrado (0x04), desincronización (0x02), longitud (0x01)
                if (f.flags and 0x04 != 0) { encrypted = true; continue }
                var skip = 0
                if (f.flags and 0x40 != 0) skip += 1
                if (f.flags and 0x01 != 0) skip += 4
                if (skip > body.size) continue
                body = body.copyOfRange(skip, body.size)
                if (f.flags and 0x02 != 0 || wholeUnsync) body = resync(body)
                if (f.flags and 0x08 != 0) body = inflate(body) ?: continue
            }
            if (body.isEmpty()) continue
            try {
                when {
                    major == 2 && f.id == "PIC" -> pictures += pic22(body)
                    id == "APIC" -> pictures += apic(body)
                    id == "TXXX" -> {
                        val enc = body[0].toInt()
                        val (desc, next) = string(enc, body, 1)
                        for (v in texts(enc, body, next)) items += Item("TXXX:$desc", v)
                    }
                    id == "WXXX" -> {
                        val enc = body[0].toInt()
                        val (desc, next) = string(enc, body, 1)
                        items += Item("WXXX:$desc", Bytes.latin1(body, next, body.size - next).trimEnd('\u0000'))
                    }
                    id == "COMM" || id == "USLT" -> {
                        if (body.size < 4) continue
                        val enc = body[0].toInt()
                        val lang = Bytes.latin1(body, 1, 3)
                        val (desc, next) = string(enc, body, 4)
                        val text = texts(enc, body, next)
                        for (v in text.ifEmpty { listOf("") }) items += Item("$id:$desc:$lang", v)
                    }
                    id == "TYER" -> year = texts(body[0].toInt(), body, 1).firstOrNull() ?: ""
                    id == "TDAT" -> ddmm = texts(body[0].toInt(), body, 1).firstOrNull() ?: ""
                    id == "TIME" -> hhmm = texts(body[0].toInt(), body, 1).firstOrNull() ?: ""
                    id == "TORY" -> items += Item("TDOR", texts(body[0].toInt(), body, 1).firstOrNull() ?: "")
                    id == "IPLS" -> for (v in texts(body[0].toInt(), body, 1, split = true)) items += Item("TIPL", v)
                    id in DROPPED_IN_24 -> opaque += Opaque(id, body)
                    id == "TCON" -> for (v in texts(body[0].toInt(), body, 1)) {
                        for (g in Genres.fromTcon(v)) items += Item("TCON", g)
                    }
                    id[0] == 'T' -> for (v in texts(body[0].toInt(), body, 1, split = true)) items += Item(id, v)
                    id[0] == 'W' -> items += Item(id, Bytes.latin1(body, 0, body.size).trimEnd('\u0000'))
                    else -> opaque += Opaque(id, body)
                }
            } catch (_: IndexOutOfBoundsException) {
                // un marco roto se guarda tal cual, sin entenderlo
                opaque += Opaque(id, body)
            }
        }
        // La fecha de 2.3, en la forma de 2.4: «2003-05-17T10:30»
        if (year.isNotEmpty()) {
            var date = year
            if (ddmm.length == 4 && ddmm.all { it.isDigit() }) {
                date += "-" + ddmm.substring(2, 4) + "-" + ddmm.substring(0, 2)
                if (hhmm.length == 4 && hhmm.all { it.isDigit() }) date += "T" + hhmm.substring(0, 2) + ":" + hhmm.substring(2, 4)
            }
            // (antes que nada que no fuera fecha, en su sitio de siempre)
            items += Item("TDRC", date)
        }
        return Parsed(Tag(items.filter { it.value.isNotEmpty() }, pictures, opaque), major, encrypted)
    }

    private fun inflate(b: ByteArray): ByteArray? {
        val inflater = Inflater()
        inflater.setInput(b)
        val out = Out()
        val buf = ByteArray(8192)
        try {
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null
                out.bytes(buf.copyOf(n))
            }
        } catch (_: java.util.zip.DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }

    private fun charset(enc: Int) = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun wide(enc: Int) = enc == 1 || enc == 2

    /** The string of encoding ENC from POS to its terminator, and the position after it. */
    fun string(enc: Int, b: ByteArray, pos: Int): Pair<String, Int> {
        var end = pos
        if (wide(enc)) {
            while (end + 1 < b.size && !(b[end].toInt() == 0 && b[end + 1].toInt() == 0)) end += 2
            val s = decode(enc, b, pos, minOf(end, b.size))
            return s to minOf(end + 2, b.size)
        }
        while (end < b.size && b[end].toInt() != 0) end++
        return decode(enc, b, pos, end) to minOf(end + 1, b.size)
    }

    private fun decode(enc: Int, b: ByteArray, from: Int, to: Int): String {
        if (to <= from) return ""
        // UTF-16 sin BOM se lee como big-endian (lo que hace Java), aunque muchos escriben little-endian con BOM
        return String(b, from, to - from, charset(enc))
    }

    /** The strings of encoding ENC from POS to the end. With SPLIT, separated by their terminators (as 2.4 keeps
     * several values); else the whole rest is one value (a comment can have line breaks, never a terminator). */
    fun texts(enc: Int, b: ByteArray, pos: Int, split: Boolean = true): List<String> {
        val out = mutableListOf<String>()
        var p = pos
        while (p < b.size) {
            val (s, next) = string(enc, b, p)
            out += s
            if (next <= p) break
            p = next
            if (!split) break
        }
        // (el último terminador no abre un valor vacío)
        while (out.size > 1 && out.last().isEmpty()) out.removeAt(out.size - 1)
        return out
    }

    private fun apic(b: ByteArray): Picture {
        val enc = b[0].toInt()
        val (mime, next) = string(0, b, 1)
        val type = b[next].toInt() and 0xFF
        val (desc, dataAt) = string(enc, b, next + 1)
        val data = b.copyOfRange(dataAt, b.size)
        return Picture(type, mime.ifEmpty { Picture.sniff(data) }.lowercase().let { if (it == "image/jpg") "image/jpeg" else it },
            desc, data)
    }

    // 2.2: three letters for the image format instead of a MIME type
    private fun pic22(b: ByteArray): Picture {
        val enc = b[0].toInt()
        val format = Bytes.latin1(b, 1, 3).uppercase()
        val type = b[4].toInt() and 0xFF
        val (desc, dataAt) = string(enc, b, 5)
        val data = b.copyOfRange(dataAt, b.size)
        val mime = when (format) { "JPG" -> "image/jpeg"; "PNG" -> "image/png"; else -> Picture.sniff(data) }
        return Picture(type, mime, desc, data)
    }

    // --- escribir

    /**
     * The ID3v2 tag of TAG, version MAJOR (3 or 4): header, frames and then PADDING zeros. With FIT > 0 the
     * padding fills the tag to FIT bytes if it can, so that it takes the place of the old one.
     */
    fun write(tag: Tag, major: Int, padding: Int, fit: Int = 0): ByteArray {
        val frames = Out()
        for ((id, body) in bodies(tag, major)) frames.bytes(frame(id, body, major))
        val bare = 10 + frames.size
        val pad = if (fit >= bare) fit - bare else padding
        val out = Out().latin1("ID3").byte(major).byte(0).byte(0)
        out.bytes(Bytes.syncsafeBytes(frames.size + pad))
        out.bytes(frames.toByteArray()).zeros(pad)
        return out.toByteArray()
    }

    /** The size of the tag of TAG without padding. */
    fun bareSize(tag: Tag, major: Int): Int = 10 + bodies(tag, major).sumOf { 10 + it.second.size }

    private fun frame(id: String, body: ByteArray, major: Int): ByteArray {
        val out = Out().latin1(id)
        if (major == 4) out.bytes(Bytes.syncsafeBytes(body.size)) else out.be32(body.size.toLong())
        return out.be16(0).bytes(body).toByteArray()
    }

    /** The frames of TAG, as (id, body), in the order of its items; pictures and the frames kept go last. */
    private fun bodies(tag: Tag, major: Int): List<Pair<String, ByteArray>> {
        val out = mutableListOf<Pair<String, ByteArray>>()
        val groups = LinkedHashMap<String, MutableList<String>>()
        for (it in tag.items) if (it.value.isNotEmpty()) groups.getOrPut(it.key) { mutableListOf() } += it.value
        for ((key, values) in groups) {
            val id = key.substringBefore(':')
            if (id.length != 4) continue
            when {
                id == "TXXX" -> out += id to textBody(major, listOf(key.substringAfter(':', "")) + values, joinFirst = 1)
                id == "WXXX" -> for (v in values) {
                    val desc = key.substringAfter(':', "")
                    val enc = encoding(major, listOf(desc))
                    out += id to Out().byte(enc).bytes(encode(enc, desc, true)).latin1(v.latin1Safe()).toByteArray()
                }
                id == "COMM" || id == "USLT" -> {
                    val parts = key.split(':')
                    val desc = parts.getOrElse(1) { "" }
                    val lang = parts.getOrElse(2) { "eng" }.padEnd(3, ' ').take(3)
                    val text = join(major, values)
                    val enc = encoding(major, listOf(desc, text))
                    out += id to Out().byte(enc).latin1(lang.latin1Safe()).bytes(encode(enc, desc, true))
                        .bytes(encode(enc, text, false)).toByteArray()
                }
                id == "TDRC" && major == 3 -> out += date23(values.first())
                id == "TDOR" && major == 3 -> out += "TORY" to textBody(3, listOf(values.first().take(4)))
                id == "TIPL" || id == "TMCL" -> {
                    // 2.3 has one list of people for both, with the parts kept apart by terminators
                    if (major == 3) {
                        val all = (groups["TIPL"] ?: emptyList<String>()) + (groups["TMCL"] ?: emptyList())
                        if (out.none { it.first == "IPLS" }) out += "IPLS" to textBody(3, all, terminators = true)
                    } else out += id to textBody(4, values)
                }
                id[0] == 'T' -> out += id to textBody(major, values)
                id[0] == 'W' -> for (v in values) out += id to v.latin1Safe().toByteArray(Charsets.ISO_8859_1)
            }
        }
        for (p in tag.pictures) {
            val enc = encoding(major, listOf(p.description))
            out += "APIC" to Out().byte(enc).latin1(p.mime.latin1Safe()).byte(0).byte(p.type)
                .bytes(encode(enc, p.description, true)).bytes(p.data).toByteArray()
        }
        for (o in tag.opaque) {
            // (lo que 2.4 ya no admite no se escribe en 2.4)
            if (major == 4 && o.key in DROPPED_IN_24) continue
            if (o.key.length == 4) out += o.key to o.data
        }
        return out
    }

    /** The date "2003-05-17T10:30" in the three frames of 2.3: TYER 2003, TDAT 1705, TIME 1030. */
    private fun date23(date: String): List<Pair<String, ByteArray>> {
        val out = mutableListOf("TYER" to textBody(3, listOf(date.take(4))))
        val m = Regex("""^\d{4}-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?""").find(date)
        if (m != null) {
            out += "TDAT" to textBody(3, listOf(m.groupValues[2] + m.groupValues[1]))
            if (m.groupValues[3].isNotEmpty()) out += "TIME" to textBody(3, listOf(m.groupValues[3] + m.groupValues[4]))
        }
        // (si no es una fecha que 2.3 entienda, el año se queda solo, y si no hay año, el texto entero)
        if (!date.take(4).all { it.isDigit() }) return listOf("TYER" to textBody(3, listOf(date)))
        return out
    }

    /** Several values as one text: 2.4 keeps them apart with terminators, 2.3 with "/". */
    private fun join(major: Int, values: List<String>): String = values.joinToString(if (major == 4) "\u0000" else "/")

    /**
     * The body of a text frame with VALUES. The first JOINFIRST values go apart, each with its terminator (the
     * description of TXXX); the rest are joined as the version wants, or with TERMINATORS each.
     */
    private fun textBody(major: Int, values: List<String>, joinFirst: Int = 0, terminators: Boolean = false): ByteArray {
        val enc = encoding(major, values)
        val out = Out().byte(enc)
        for (i in 0 until joinFirst) out.bytes(encode(enc, values[i], true))
        val rest = values.drop(joinFirst)
        if (terminators) for (v in rest) out.bytes(encode(enc, v, true))
        else out.bytes(encode(enc, join(major, rest), false))
        return out.toByteArray()
    }

    /** Latin-1 when every text fits in it; else UTF-8 in 2.4 and UTF-16 in 2.3, which has no UTF-8. */
    private fun encoding(major: Int, texts: List<String>): Int =
        if (texts.all { s -> s.all { it.code < 256 } }) 0 else if (major == 4) 3 else 1

    private fun encode(enc: Int, s: String, terminate: Boolean): ByteArray {
        val bytes = when (enc) {
            // UTF-16 con su BOM, little-endian, como casi todos
            1 -> byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + s.toByteArray(Charsets.UTF_16LE)
            3 -> s.toByteArray(Charsets.UTF_8)
            else -> s.toByteArray(Charsets.ISO_8859_1)
        }
        if (!terminate) return bytes
        return bytes + ByteArray(if (enc == 1 || enc == 2) 2 else 1)
    }

    private fun String.latin1Safe(): String = map { if (it.code < 256) it else '?' }.joinToString("")

    // --- ID3v1: los 128 bytes del final

    /** The items of an ID3v1 tag (the 128 bytes at the end of a file), with ID3v2 keys. */
    fun parseV1(b: ByteArray): List<Item> {
        fun field(from: Int, len: Int): String =
            String(b, from, len, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
        val out = mutableListOf<Item>()
        fun add(key: String, v: String) { if (v.isNotEmpty()) out += Item(key, v) }
        add("TIT2", field(3, 30))
        add("TPE1", field(33, 30))
        add("TALB", field(63, 30))
        add("TDRC", field(93, 4))
        // ID3v1.1: un cero y luego el número de pista, en los dos últimos bytes del comentario
        val v11 = b[125].toInt() == 0 && b[126].toInt() != 0
        add("COMM::eng", field(97, if (v11) 28 else 30))
        if (v11) add("TRCK", (b[126].toInt() and 0xFF).toString())
        Genres.name(b[127].toInt() and 0xFF)?.let { add("TCON", it) }
        return out
    }

    /** An ID3v1.1 tag with the values of TAG (cut to fit, Latin-1). */
    fun writeV1(tag: Tag): ByteArray {
        val b = ByteArray(128)
        "TAG".toByteArray(Charsets.ISO_8859_1).copyInto(b)
        fun put(text: String, at: Int, len: Int) {
            val bytes = text.latin1Safe().toByteArray(Charsets.ISO_8859_1)
            bytes.copyInto(b, at, 0, minOf(len, bytes.size))
        }
        fun first(key: String) = tag.values(key).firstOrNull() ?: ""
        put(first("TIT2"), 3, 30)
        put(first("TPE1"), 33, 30)
        put(first("TALB"), 63, 30)
        put(first("TDRC").take(4), 93, 4)
        put(tag.items.firstOrNull { it.key.startsWith("COMM:") }?.value ?: "", 97, 28)
        val track = first("TRCK").substringBefore('/').trim().toIntOrNull() ?: 0
        b[126] = (if (track in 1..255) track else 0).toByte()
        // sin género conocido, 255: ninguno
        val genre = Genres.number(first("TCON"))
        b[127] = (if (genre in 0..254) genre else 255).toByte()
        return b
    }
}

/** An MP3 file: an ID3v2 tag at the start (or none), the MPEG audio, and maybe an ID3v1 tag at the end. */
class Mp3File private constructor(
    override val tag: Tag,
    override val audioStart: Long,
    override val audioEnd: Long,
    private val v2: Int,
    private val hasV1: Boolean,
    private val encrypted: Boolean,
    override val info: AudioInfo?,
) : TagFile(Format.MP3) {
    companion object {
        fun read(src: Source): Mp3File {
            val start = src.read(0, 10)
            val header = Id3.header(start)
            var tag = Tag()
            var audioStart = 0L
            var v2 = 0
            var encrypted = false
            if (header != null) {
                val whole = Bytes.exact(src, 0, header.second)
                val parsed = Id3.parse(whole)
                tag = parsed.tag
                v2 = parsed.version
                encrypted = parsed.encrypted
                audioStart = header.second.toLong()
            }
            var audioEnd = src.size
            var hasV1 = false
            if (src.size - audioStart >= 128) {
                val last = src.read(src.size - 128, 128)
                if (Bytes.latin1(last, 0, 3) == "TAG") {
                    hasV1 = true
                    audioEnd = src.size - 128
                    // Sin ID3v2, lo de ID3v1 es lo que hay
                    if (header == null) tag = Tag(Id3.parseV1(last))
                }
            }
            val info = Mpeg.info(src, audioStart, audioEnd)
            if (header == null && info == null) throw TagException(TagException.Kind.UNKNOWN, "no ID3 tag and no MPEG audio")
            return Mp3File(tag, audioStart, audioEnd, v2, hasV1, encrypted, info)
        }
    }

    override val version: String get() = when {
        v2 > 0 -> "ID3v2.$v2" + if (hasV1) " + ID3v1" else ""
        hasV1 -> "ID3v1"
        else -> "—"
    }

    override fun build(src: Source, tag: Tag, options: Options): Rebuild {
        if (encrypted) unsupported("the ID3v2 tag has encrypted frames")
        val major = if (options.id3Version == 4) 4 else 3
        val empty = tag.items.isEmpty() && tag.pictures.isEmpty() && tag.opaque.isEmpty()
        // Sin etiquetas y sin etiqueta vieja, nada; con una vieja, una vacía del mismo tamaño
        val head = when {
            empty && audioStart == 0L -> ByteArray(0)
            else -> {
                val bare = Id3.bareSize(tag, major)
                val fit = if (bare <= audioStart) audioStart.toInt() else 0
                Id3.write(tag, major, options.padding, fit)
            }
        }
        val tail = if (hasV1) Id3.writeV1(tag) else ByteArray(0)
        return Rebuild(head, tail)
    }
}
