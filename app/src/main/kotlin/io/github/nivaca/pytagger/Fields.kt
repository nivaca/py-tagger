// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los campos que muestra el editor (título, artista, pista...) y dónde va
 * cada uno en cada formato: TIT2 en ID3, TITLE en Vorbis, ©nam en MP4.
 * Los mismos nombres que usan Picard y mutagen, para que los demás
 * programas los encuentren.
 *
 * La pista y su total van juntos en ID3 («3/12») y en MP4 (trkn), y
 * separados en Vorbis (TRACKNUMBER y TRACKTOTAL); el disco igual.
 */
package io.github.nivaca.pytagger

enum class Field(val id3: String, val vorbis: String, val mp4: String, val basic: Boolean, val multiline: Boolean = false) {
    TITLE("TIT2", "TITLE", "©nam", true),
    ARTIST("TPE1", "ARTIST", "©ART", true),
    ALBUM("TALB", "ALBUM", "©alb", true),
    ALBUM_ARTIST("TPE2", "ALBUMARTIST", "aART", true),
    DATE("TDRC", "DATE", "©day", true),
    TRACK("TRCK", "TRACKNUMBER", "trkn", true),
    TRACK_TOTAL("TRCK", "TRACKTOTAL", "trkn", true),
    DISC("TPOS", "DISCNUMBER", "disk", true),
    DISC_TOTAL("TPOS", "DISCTOTAL", "disk", true),
    GENRE("TCON", "GENRE", "©gen", true),
    COMMENT("COMM", "COMMENT", "©cmt", true, multiline = true),
    COMPOSER("TCOM", "COMPOSER", "©wrt", false),
    LYRICIST("TEXT", "LYRICIST", "----:com.apple.iTunes:LYRICIST", false),
    CONDUCTOR("TPE3", "CONDUCTOR", "----:com.apple.iTunes:CONDUCTOR", false),
    GROUPING("TIT1", "GROUPING", "©grp", false),
    BPM("TBPM", "BPM", "tmpo", false),
    LABEL("TPUB", "LABEL", "----:com.apple.iTunes:LABEL", false),
    COPYRIGHT("TCOP", "COPYRIGHT", "cprt", false),
    ISRC("TSRC", "ISRC", "----:com.apple.iTunes:ISRC", false),
    ENCODED_BY("TENC", "ENCODEDBY", "©too", false),
    LYRICS("USLT", "LYRICS", "©lyr", false, multiline = true);

    /** Whether the field is a number and its total, kept together in ID3 and MP4. */
    val paired: Boolean get() = this == TRACK || this == TRACK_TOTAL || this == DISC || this == DISC_TOTAL

    fun key(format: Format): String = when (format) {
        Format.MP3 -> id3
        Format.MP4 -> mp4
        else -> vorbis
    }
}

object Fields {
    /** The values of FIELD in TAG of a FORMAT file. */
    fun get(format: Format, tag: Tag, field: Field): List<String> {
        if (field.paired) {
            val (n, total) = pair(format, tag, field)
            val v = if (field == Field.TRACK || field == Field.DISC) n else total
            return if (v.isEmpty()) emptyList() else listOf(v)
        }
        return when {
            format == Format.MP3 && (field == Field.COMMENT || field == Field.LYRICS) ->
                id3Key(tag, field.id3)?.let { tag.values(it) } ?: emptyList()
            format == Format.MP3 || format == Format.MP4 -> tag.values(field.key(format))
            field == Field.COMMENT -> tag.values("COMMENT", true).ifEmpty { tag.values("DESCRIPTION", true) }
            else -> tag.values(field.vorbis, true)
        }
    }

    /** TAG with FIELD set to VALUES (none removes it). */
    fun set(format: Format, tag: Tag, field: Field, values: List<String>): Tag {
        val clean = values.map { it.trim('\u0000') }.filter { it.isNotBlank() }
        if (field.paired) {
            var (n, total) = pair(format, tag, field)
            val v = clean.firstOrNull()?.trim() ?: ""
            if (field == Field.TRACK || field == Field.DISC) n = v else total = v
            return setPair(format, tag, field, n, total)
        }
        return when {
            format == Format.MP3 && (field == Field.COMMENT || field == Field.LYRICS) -> {
                // El comentario sin descripción (los de iTunes, con la suya, quedan aparte)
                val old = id3Key(tag, field.id3)
                val key = old ?: "${field.id3}::eng"
                var t = tag
                for (k in tag.items.map { it.key }.distinct()) if (k != key && isPlain(k, field.id3)) t = t.with(k, emptyList())
                t.with(key, clean)
            }
            format == Format.MP3 || format == Format.MP4 -> tag.with(field.key(format), clean)
            field == Field.COMMENT -> {
                val key = if (tag.values("COMMENT", true).isEmpty() && tag.values("DESCRIPTION", true).isNotEmpty())
                    "DESCRIPTION" else "COMMENT"
                tag.with(key, clean, ignoreCase = true)
            }
            else -> tag.with(field.vorbis, clean, ignoreCase = true)
        }
    }

    // «COMM::eng», sin descripción: el comentario de verdad
    private fun isPlain(key: String, id: String): Boolean {
        val parts = key.split(':')
        return parts.size == 3 && parts[0] == id && parts[1].isEmpty()
    }

    private fun id3Key(tag: Tag, id: String): String? = tag.items.firstOrNull { isPlain(it.key, id) }?.key

    /** The number and the total of the pair FIELD belongs to. */
    private fun pair(format: Format, tag: Tag, field: Field): Pair<String, String> {
        val track = field == Field.TRACK || field == Field.TRACK_TOTAL
        return when (format) {
            Format.MP3, Format.MP4 -> {
                val v = tag.values(if (track) Field.TRACK.key(format) else Field.DISC.key(format)).firstOrNull() ?: ""
                split(v)
            }
            else -> {
                val v = tag.values(if (track) "TRACKNUMBER" else "DISCNUMBER", true).firstOrNull() ?: ""
                val (n, inline) = split(v)
                val total = tag.values(if (track) "TRACKTOTAL" else "DISCTOTAL", true).firstOrNull()
                    ?: tag.values(if (track) "TOTALTRACKS" else "TOTALDISCS", true).firstOrNull() ?: inline
                n to total.trim()
            }
        }
    }

    private fun split(v: String): Pair<String, String> =
        v.substringBefore('/').trim() to v.substringAfter('/', "").trim().let { if (it == "0") "" else it }

    private fun setPair(format: Format, tag: Tag, field: Field, n: String, total: String): Tag {
        val track = field == Field.TRACK || field == Field.TRACK_TOTAL
        return when (format) {
            Format.MP3, Format.MP4 -> {
                val key = if (track) Field.TRACK.key(format) else Field.DISC.key(format)
                // sin número no hay nada que guardar; el total solo, en MP4, va con un cero
                val v = when {
                    n.isEmpty() && total.isEmpty() -> ""
                    total.isEmpty() -> n
                    n.isEmpty() && format == Format.MP4 -> "0/$total"
                    n.isEmpty() -> ""
                    else -> "$n/$total"
                }
                tag.with(key, listOf(v))
            }
            else -> {
                var t = tag.with(if (track) "TRACKNUMBER" else "DISCNUMBER", listOf(n), ignoreCase = true)
                t = t.with(if (track) "TOTALTRACKS" else "TOTALDISCS", emptyList(), ignoreCase = true)
                t.with(if (track) "TRACKTOTAL" else "DISCTOTAL", listOf(total), ignoreCase = true)
            }
        }
    }
}
