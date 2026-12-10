// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los patrones de nombres: «%track% - %artist% - %title%» lee los campos
 * en el nombre de un archivo (Nombre → etiquetas) o arma el nombre con las
 * etiquetas (Etiquetas → nombre). Fuera de los marcadores, el texto debe
 * coincidir tal cual. %ignore% salta una parte del nombre.
 *
 * En Nombre → etiquetas, cada «/» del patrón es una carpeta: con
 * «%artist%/%album%/%track% - %title%» se leen también las dos carpetas
 * que hay encima del archivo.
 *
 * Al armar un nombre, lo que va entre corchetes solo aparece si todos sus
 * marcadores tienen valor: «%title%[ (%composer%)]». Unos corchetes sin
 * marcadores se dejan tal cual («[Live]»).
 */
package io.github.nivaca.pytagger

object Patterns {
    /** The placeholders and their fields; %ignore% has none. */
    val PLACEHOLDERS: Map<String, Field?> = linkedMapOf(
        "title" to Field.TITLE, "artist" to Field.ARTIST, "album" to Field.ALBUM,
        "albumartist" to Field.ALBUM_ARTIST, "year" to Field.DATE, "date" to Field.DATE,
        "track" to Field.TRACK, "tracktotal" to Field.TRACK_TOTAL, "disc" to Field.DISC,
        "disctotal" to Field.DISC_TOTAL, "genre" to Field.GENRE, "composer" to Field.COMPOSER,
        // los campos de «Más campos» (menos la letra, de varias líneas)
        "conductor" to Field.CONDUCTOR, "lyricist" to Field.LYRICIST, "grouping" to Field.GROUPING,
        "label" to Field.LABEL, "comment" to Field.COMMENT, "copyright" to Field.COPYRIGHT, "bpm" to Field.BPM,
        "isrc" to Field.ISRC, "encodedby" to Field.ENCODED_BY,
        "ignore" to null,
    )

    // los que solo pueden ser números
    private val NUMBERS = setOf("track", "tracktotal", "disc", "disctotal", "year", "bpm")

    private val MARK = Regex("%([a-z]+)%")

    /** The names in PATTERN that are not placeholders ("" if none). */
    fun unknown(pattern: String): List<String> =
        MARK.findAll(pattern).map { it.groupValues[1] }.filter { it !in PLACEHOLDERS }.toList()

    /** How many folders PATTERN reads: the "/" outside its placeholders. */
    fun levels(pattern: String): Int = MARK.replace(pattern, "").count { it == '/' }

    /** NAME as PATTERN sees it: with as many of DIRS (the folders above it) as the pattern reads, joined by "/". */
    fun subject(pattern: String, name: String, dirs: List<String>): String {
        val n = levels(pattern)
        return if (n == 0) name else (dirs.takeLast(n) + name).joinToString("/")
    }

    /** The fields PATTERN reads from NAME (its extension left out), or null if NAME does not match. Each "/" of
     * PATTERN stands for one of DIRS, the folders above the file (the nearest last). */
    fun parse(pattern: String, name: String, dirs: List<String> = emptyList()): Map<Field, String>? {
        var base = name.substringBeforeLast('.')
        // Las carpetas de encima, tantas como «/» tenga el patrón
        val up = levels(pattern)
        if (up > 0) {
            if (dirs.size < up) return null
            base = (dirs.takeLast(up) + base).joinToString("/")
        }
        return read(pattern, base, folders = true)
    }

    /** The fields PATTERN reads in TEXT, all of it, or null if TEXT does not match. With FOLDERS, a placeholder
     * never takes a "/", which parts folders. */
    fun read(pattern: String, text: String, folders: Boolean = false): Map<Field, String>? {
        val base = text
        val names = mutableListOf<String>()
        val regex = StringBuilder("^")
        var last = 0
        for (m in MARK.findAll(pattern)) {
            regex.append(Regex.escape(pattern.substring(last, m.range.first)))
            val n = m.groupValues[1]
            if (n !in PLACEHOLDERS) return null
            names += n
            // numbers take digits only; the rest as little as it can, inside one folder
            regex.append(when {
                n in NUMBERS -> "\\s*(\\d+)\\s*"
                folders -> "([^/]+?)"
                else -> "(.+?)"
            })
            last = m.range.last + 1
        }
        regex.append(Regex.escape(pattern.substring(last))).append("$")
        val m = Regex(regex.toString()).find(base) ?: return null
        val out = LinkedHashMap<Field, String>()
        for ((i, n) in names.withIndex()) {
            val field = PLACEHOLDERS[n] ?: continue
            var v = m.groupValues[i + 1].trim()
            // «03» es la pista 3
            if (n in setOf("track", "tracktotal", "disc", "disctotal")) v = v.trimStart('0').ifEmpty { "0" }
            out[field] = v
        }
        return out
    }

    /**
     * The new file name from PATTERN and the field values VALUE, keeping the extension of NAME. Track numbers
     * get two digits ("03"); characters that file names cannot have become "_". Null if the result is empty.
     */
    fun format(pattern: String, name: String, value: (Field) -> String): String? {
        val text = expand(pattern, forName = true, value = value)
        // Un campo vacío deja separadores sueltos: «- Título», «A -  - B»; se quitan
        val clean = safe(text).replace(Regex("(\\s*[-–]\\s*){2,}"), " - ").trim(' ', '-', '–', '.')
        if (clean.isEmpty()) return null
        // a folder (NAME empty) has no extension to keep
        val ext = name.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext == name) clean else "$clean.$ext"
    }

    // lo que va entre corchetes: [ (%composer%)]
    private val OPTIONAL = Regex("\\[([^\\[\\]]*)\\]")

    /**
     * PATTERN with each placeholder replaced by the first line of its VALUE. A part in brackets is kept, without
     * them, only if all its placeholders have a value; brackets without placeholders stay as they are. FOR_NAME
     * cuts the year to four digits and gives track numbers two ("03").
     */
    fun expand(pattern: String, forName: Boolean = false, value: (Field) -> String): String {
        fun one(n: String): String {
            val field = PLACEHOLDERS[n] ?: return ""
            var v = value(field).lineSequence().firstOrNull()?.trim() ?: ""
            if (forName && n == "year") v = v.take(4)
            if (forName && n == "track" && v.toIntOrNull() != null) v = v.padStart(2, '0')
            return v
        }
        fun marks(text: String) = MARK.replace(text) { one(it.groupValues[1]) }
        // En una sola pasada: las partes entre corchetes, y el texto entre ellas
        val out = StringBuilder()
        var last = 0
        for (m in OPTIONAL.findAll(pattern)) {
            out.append(marks(pattern.substring(last, m.range.first)))
            val inner = m.groupValues[1]
            val names = MARK.findAll(inner).map { it.groupValues[1] }.toList()
            when {
                // brackets without placeholders are plain text
                names.isEmpty() -> out.append(m.value)
                names.all { one(it).isNotEmpty() } -> out.append(marks(inner))
            }
            last = m.range.last + 1
        }
        return out.append(marks(pattern.substring(last))).toString()
    }

    /** NAME without the characters that file systems refuse. */
    fun safe(name: String): String = name.map { c ->
        if (c in "/\\:*?\"<>|" || c.code < 32) '_' else c
    }.joinToString("")
}
