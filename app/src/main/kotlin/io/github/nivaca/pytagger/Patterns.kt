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
 */
package io.github.nivaca.pytagger

object Patterns {
    /** The placeholders and their fields; %ignore% has none. */
    val PLACEHOLDERS: Map<String, Field?> = linkedMapOf(
        "title" to Field.TITLE, "artist" to Field.ARTIST, "album" to Field.ALBUM,
        "albumartist" to Field.ALBUM_ARTIST, "year" to Field.DATE, "date" to Field.DATE,
        "track" to Field.TRACK, "tracktotal" to Field.TRACK_TOTAL, "disc" to Field.DISC,
        "disctotal" to Field.DISC_TOTAL, "genre" to Field.GENRE, "composer" to Field.COMPOSER,
        "ignore" to null,
    )

    // los que solo pueden ser números
    private val NUMBERS = setOf("track", "tracktotal", "disc", "disctotal", "year")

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
        val names = mutableListOf<String>()
        val regex = StringBuilder("^")
        var last = 0
        for (m in MARK.findAll(pattern)) {
            regex.append(Regex.escape(pattern.substring(last, m.range.first)))
            val n = m.groupValues[1]
            if (n !in PLACEHOLDERS) return null
            names += n
            // numbers take digits only; the rest as little as it can, inside one folder
            regex.append(if (n in NUMBERS) "\\s*(\\d+)\\s*" else "([^/]+?)")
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
        val text = MARK.replace(pattern) { m ->
            val n = m.groupValues[1]
            val field = PLACEHOLDERS[n] ?: return@replace ""
            var v = value(field).lineSequence().firstOrNull()?.trim() ?: ""
            if (n == "year") v = v.take(4)
            if (n == "track" && v.toIntOrNull() != null) v = v.padStart(2, '0')
            v
        }
        // Un campo vacío deja separadores sueltos: «- Título», «A -  - B»; se quitan
        val clean = safe(text).replace(Regex("(\\s*[-–]\\s*){2,}"), " - ").trim(' ', '-', '–', '.')
        if (clean.isEmpty()) return null
        val ext = name.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext == name) clean else "$clean.$ext"
    }

    /** NAME without the characters that file systems refuse. */
    fun safe(name: String): String = name.map { c ->
        if (c in "/\\:*?\"<>|" || c.code < 32) '_' else c
    }.joinToString("")
}
