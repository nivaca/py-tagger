// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La lógica de las herramientas para varios archivos, sin Android, para
 * poder probarla: llenar campos con otros campos, una lista de pistas
 * pegada como texto, las opciones de la numeración, el nombre de una
 * carpeta según las etiquetas de sus archivos, las listas de reproducción
 * (.m3u) y los filtros rápidos de la lista.
 *
 * Las ideas vienen de Kid3, de Urs Fleisch (GPL 2 o posterior): solo se
 * leyó su manual; el código es propio.
 */
package io.github.nivaca.pytagger

object Helpers {
    // --- campos a partir de otros campos

    /** A way to fill fields from others: the text made from FROM is read with each of READS, until one fits. */
    class Fill(val from: String, val reads: List<String>)

    /** The ready-made fills, in the order of R.array.fill_presets (the last one is a way of one's own). */
    val PRESETS = listOf(
        // «01 Intro», «01 - Intro», «01. Intro»
        Fill("%title%", listOf("%track% - %title%", "%track%. %title%", "%track%) %title%", "%track% %title%")),
        Fill("%title%", listOf("%artist% - %title%")),
        Fill("%artist%", listOf("%albumartist%")),
    )

    /** The first value of FIELD in TAG, or "". */
    fun first(format: Format, tag: Tag, field: Field): String = Fields.get(format, tag, field).firstOrNull() ?: ""

    /** The fields FILL reads in TAG (those set already left out with ONLY_EMPTY), or null if none fits. */
    fun reads(format: Format, tag: Tag, fill: Fill, onlyEmpty: Boolean): Map<Field, String>? {
        val text = Patterns.expand(fill.from) { first(format, tag, it) }.trim()
        if (text.isEmpty()) return null
        // the first way of reading that fits
        val found = fill.reads.firstNotNullOfOrNull { Patterns.read(it, text) } ?: return null
        val wanted = found.filter { (f, v) -> v.isNotEmpty() && !(onlyEmpty && first(format, tag, f).isNotEmpty()) }
        return wanted.ifEmpty { null }
    }

    /** TAG with the fields FILL reads in it. */
    fun fill(format: Format, tag: Tag, fill: Fill, onlyEmpty: Boolean): Tag {
        var t = tag
        for ((f, v) in reads(format, tag, fill, onlyEmpty) ?: return tag) t = Fields.set(format, t, f, listOf(v))
        return t
    }

    // --- una lista de pistas pegada

    // «1.», «01 -», «1)», «A1», «Track 3:» al principio de una línea
    private val LEADING = Regex("^\\s*(?:(?:track|pista|cd|disc)\\s*)?[A-Za-z]?\\d{1,3}\\s*(?:[.):\\-–—]\\s*|\\s+)",
        RegexOption.IGNORE_CASE)
    // «3:45», «(3:45)», «- 1:02:10» al final
    private val TIME = Regex("\\s*[-–—]?\\s*[(\\[]?\\d{1,2}:\\d{2}(?::\\d{2})?[)\\]]?\\s*$")

    /**
     * The titles in TEXT, one a line, empty lines left out. With CLEAN, times at the end of the lines go, and so do
     * the numbers at their start, but only if every line has one (else "99 Luftballons" would lose its number).
     */
    fun titles(text: String, clean: Boolean): List<String> {
        var lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (!clean) return lines
        lines = lines.map { TIME.replace(it, "").trim() }
        if (lines.all { LEADING.containsMatchIn(it) && LEADING.replace(it, "").isNotBlank() })
            lines = lines.map { LEADING.replace(it, "").trim() }
        return lines.filter { it.isNotEmpty() }
    }

    // --- numerar

    /** How to number: from START, with zeros in front (01) if PAD, and with the total if TOTAL; or, with
     * TOTALS_ONLY, only the totals, the numbers left as they are. */
    data class Numbering(val start: Int = 1, val pad: Boolean = false, val total: Boolean = true,
                         val totalsOnly: Boolean = false)

    /** The number and the total of the I-th (from 0) of SIZE files of one folder. */
    fun number(n: Numbering, i: Int, size: Int): Pair<String, String> {
        val last = n.start + size - 1
        // dos cifras, o tres si hay más de 99
        val width = if (n.pad) maxOf(2, last.toString().length) else 1
        return (n.start + i).toString().padStart(width, '0') to last.toString()
    }

    /** TAG numbered as the I-th (from 0) of SIZE files. */
    fun numbered(format: Format, tag: Tag, n: Numbering, i: Int, size: Int): Tag {
        val (num, total) = number(n, i, size)
        var t = if (n.totalsOnly) tag else Fields.set(format, tag, Field.TRACK, listOf(num))
        if (n.total || n.totalsOnly) t = Fields.set(format, t, Field.TRACK_TOTAL, listOf(total))
        return t
    }

    // --- el nombre de una carpeta

    /** The value all of VALUES share (the empty ones left aside), or "" if they differ. */
    fun common(values: List<String>): String = values.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        .singleOrNull() ?: ""

    /**
     * The new name of folder NAME, from PATTERN and the tags TAGS of the files in it: each field is the value they
     * all share, else empty. %folder% is the name it has now. Null if the name would be empty.
     */
    fun folderName(pattern: String, name: String, tags: List<Pair<Format, Tag>>): String? {
        // %folder% no es un campo: se pone antes que lo demás
        val p = pattern.replace("%folder%", name.replace("%", ""))
        return Patterns.format(p, "") { f -> common(tags.map { (format, tag) -> first(format, tag, f) }) }
    }

    // --- listas de reproducción

    /** The path of a file NAME in folder DIRS, as a playlist in folder HERE writes it ("../" to go up). */
    fun relative(here: List<String>, dirs: List<String>, name: String): String {
        var same = 0
        while (same < here.size && same < dirs.size && here[same] == dirs[same]) same++
        return (List(here.size - same) { ".." } + dirs.drop(same) + name).joinToString("/")
    }

    /** One file of a playlist: its path, its length in seconds (-1 if unknown) and what it shows. */
    class Track(val path: String, val seconds: Int, val title: String)

    /** An extended M3U playlist of TRACKS. */
    fun m3u(tracks: List<Track>): String = buildString {
        append("#EXTM3U\n")
        for (t in tracks) {
            append("#EXTINF:").append(t.seconds).append(',').append(t.title.replace('\n', ' ')).append('\n')
            append(t.path).append('\n')
        }
    }

    /** What a playlist shows for a file: "Artist - Title", or the title, or NAME without its extension. */
    fun shown(format: Format, tag: Tag, name: String): String {
        val artist = first(format, tag, Field.ARTIST)
        val title = first(format, tag, Field.TITLE)
        return when {
            title.isEmpty() -> name.substringBeforeLast('.')
            artist.isEmpty() -> title
            else -> "$artist - $title"
        }
    }

    // --- filtros rápidos

    // los campos sin los cuales unas etiquetas están incompletas
    val NEEDED = listOf(Field.TITLE, Field.ARTIST, Field.ALBUM, Field.DATE, Field.TRACK, Field.GENRE)

    /** Whether TAG lacks one of the fields every file should have. */
    fun incomplete(format: Format, tag: Tag): Boolean = NEEDED.any { first(format, tag, it).isBlank() }
}
