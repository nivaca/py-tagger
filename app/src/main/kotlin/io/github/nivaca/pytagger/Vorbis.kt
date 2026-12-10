// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los comentarios de Vorbis («CLAVE=valor»), que usan FLAC, Ogg Vorbis y
 * Opus, y el bloque de imagen de FLAC, que en Ogg va dentro de un
 * comentario METADATA_BLOCK_PICTURE, en Base64. Las claves no distinguen
 * mayúsculas; se escriben en mayúsculas, como hace casi todo el mundo.
 */
package io.github.nivaca.pytagger

import java.util.Base64

object Vorbis {
    const val PICTURE_KEY = "METADATA_BLOCK_PICTURE"

    /** Comments as read: the VENDOR string, the TAG, and the position just after them. */
    class Comments(val vendor: String, val tag: Tag, val end: Int)

    /** The comments of B from POS: vendor, count and each «KEY=value», as little-endian lengths and UTF-8. */
    fun parse(b: ByteArray, pos: Int): Comments {
        fun len(at: Int): Int {
            if (at + 4 > b.size) damaged("the comments are cut")
            val n = Bytes.le32(b, at)
            if (n > b.size - at - 4) damaged("a comment says $n bytes, more than there are")
            return n.toInt()
        }
        var p = pos
        val vendorLen = len(p)
        val vendor = String(b, p + 4, vendorLen, Charsets.UTF_8)
        p += 4 + vendorLen
        if (p + 4 > b.size) damaged("the comments are cut")
        val count = Bytes.le32(b, p)
        p += 4
        val items = mutableListOf<Item>()
        val pictures = mutableListOf<Picture>()
        for (i in 0 until count) {
            val n = len(p)
            val text = String(b, p + 4, n, Charsets.UTF_8)
            p += 4 + n
            val eq = text.indexOf('=')
            // (un comentario sin «=» no vale; se deja fuera)
            if (eq <= 0) continue
            val key = text.substring(0, eq).uppercase()
            val value = text.substring(eq + 1)
            if (key == PICTURE_KEY) {
                val picture = try { picture(Base64.getDecoder().decode(value.trim())) } catch (_: Exception) { null }
                if (picture != null) { pictures += picture; continue }
            }
            items += Item(key, value)
        }
        return Comments(vendor, Tag(items, pictures), p)
    }

    /** The comments of TAG with VENDOR; with PICTURES, the pictures go as METADATA_BLOCK_PICTURE comments (Ogg). */
    fun write(vendor: String, tag: Tag, pictures: Boolean): ByteArray {
        val texts = tag.items.filter { it.value.isNotEmpty() && validKey(it.key) }
            .map { it.key.uppercase() + "=" + it.value }.toMutableList()
        if (pictures) for (p in tag.pictures) texts += PICTURE_KEY + "=" + Base64.getEncoder().encodeToString(picture(p))
        val out = Out()
        val v = vendor.toByteArray(Charsets.UTF_8)
        out.le32(v.size.toLong()).bytes(v).le32(texts.size.toLong())
        for (t in texts) {
            val bytes = t.toByteArray(Charsets.UTF_8)
            out.le32(bytes.size.toLong()).bytes(bytes)
        }
        return out.toByteArray()
    }

    /** A key may have the ASCII characters 0x20 to 0x7D, without «=». */
    fun validKey(key: String): Boolean = key.isNotEmpty() && key.all { it.code in 0x20..0x7D && it != '=' }

    /** A FLAC picture block body (without its block header). */
    fun picture(b: ByteArray): Picture {
        var p = 0
        fun int(): Long { val v = Bytes.be32(b, p); p += 4; return v }
        fun text(charset: java.nio.charset.Charset): String {
            val n = int().toInt()
            if (n < 0 || p + n > b.size) damaged("a picture is cut")
            val s = String(b, p, n, charset)
            p += n
            return s
        }
        val type = int().toInt()
        val mime = text(Charsets.ISO_8859_1)
        val desc = text(Charsets.UTF_8)
        // anchura, altura, profundidad de color y colores de la paleta: se calculan otra vez al escribir
        p += 16
        val n = int().toInt()
        if (n < 0 || p + n > b.size) damaged("a picture is cut")
        return Picture(type, mime.lowercase(), desc, b.copyOfRange(p, p + n))
    }

    fun picture(pic: Picture): ByteArray {
        val (w, h, depth) = Images.size(pic.data)
        val mime = pic.mime.toByteArray(Charsets.ISO_8859_1)
        val desc = pic.description.toByteArray(Charsets.UTF_8)
        return Out().be32(pic.type.toLong()).be32(mime.size.toLong()).bytes(mime).be32(desc.size.toLong()).bytes(desc)
            .be32(w.toLong()).be32(h.toLong()).be32(depth.toLong()).be32(0)
            .be32(pic.data.size.toLong()).bytes(pic.data).toByteArray()
    }
}

/** The size of an image, from its header: JPEG and PNG, the two that covers are. */
object Images {
    /** (width, height, bits per pixel), zeros if unknown. */
    fun size(b: ByteArray): Triple<Int, Int, Int> {
        // PNG: IHDR, the first chunk, right after the signature
        if (Picture.sniff(b) == "image/png" && b.size >= 26) {
            val w = Bytes.be32(b, 16).toInt()
            val h = Bytes.be32(b, 20).toInt()
            val bits = b[24].toInt()
            val channels = when (b[25].toInt()) { 0 -> 1; 2 -> 3; 3 -> 1; 4 -> 2; 6 -> 4; else -> 1 }
            return Triple(w, h, bits * channels)
        }
        if (Picture.sniff(b) == "image/jpeg") {
            // Se recorren los segmentos hasta un SOF (C0 a CF, menos C4, C8 y CC)
            var i = 2
            while (i + 9 < b.size) {
                if (b[i] != 0xFF.toByte()) { i++; continue }
                val marker = b[i + 1].toInt() and 0xFF
                if (marker == 0xFF) { i++; continue }
                if (marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7) { i += 2; continue }
                val len = Bytes.be16(b, i + 2)
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    val h = Bytes.be16(b, i + 5)
                    val w = Bytes.be16(b, i + 7)
                    return Triple(w, h, (b[i + 4].toInt() and 0xFF) * (b[i + 9].toInt() and 0xFF))
                }
                i += 2 + len
            }
        }
        return Triple(0, 0, 0)
    }
}
