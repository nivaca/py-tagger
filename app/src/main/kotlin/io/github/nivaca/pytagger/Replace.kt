// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Buscar y reemplazar en los campos de varios archivos: un texto (o una
 * expresión regular) por otro, y luego, si se pide, un cambio de
 * mayúsculas («Como Título», «Como oración», minúsculas, MAYÚSCULAS).
 *
 * Aquí solo está la regla y lo que hace con un texto o con unas
 * etiquetas; el diálogo está en Batch.
 */
package io.github.nivaca.pytagger

/** How the case of a text is changed after the replacing. */
enum class CaseChange { KEEP, TITLE, SENTENCE, LOWER, UPPER }

/**
 * What to do with each value: FIND replaced by WITH (nothing if FIND is empty), then CASE. With REGEX, FIND is a
 * regular expression and WITH may use $1, $2…
 */
data class Rule(
    val find: String,
    val with: String,
    val matchCase: Boolean = false,
    val regex: Boolean = false,
    val case: CaseChange = CaseChange.KEEP,
) {
    // La expresión, hecha una vez; una mal escrita lanza PatternSyntaxException
    private val pattern: Regex? by lazy {
        if (find.isEmpty()) null
        else {
            val options = if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(if (regex) find else Regex.escape(find), options)
        }
    }

    /** Throws if FIND is a regular expression that does not compile. */
    fun check() { pattern }

    /** TEXT with the rule applied. */
    fun apply(text: String): String {
        val p = pattern
        var out = if (p == null) text else p.replace(text, if (regex) with else Regex.escapeReplacement(with))
        out = Replace.case(out, case)
        return out
    }
}

object Replace {
    /** The fields of "every text field": the ones with words, not numbers, dates or codes; not the long ones. */
    val TEXT_FIELDS: List<Field> = Field.entries.filter {
        !it.paired && !it.multiline && it != Field.DATE && it != Field.BPM && it != Field.ISRC
    }

    // Una palabra empieza tras estos signos (o al principio)
    private const val STARTS = " \t([{\"«“¿¡-/&+"

    /** TEXT with its case changed. */
    fun case(text: String, change: CaseChange): String = when (change) {
        CaseChange.KEEP -> text
        CaseChange.LOWER -> text.lowercase()
        CaseChange.UPPER -> text.uppercase()
        CaseChange.SENTENCE -> {
            // la primera letra en mayúscula, las demás en minúscula
            val low = text.lowercase()
            val i = low.indexOfFirst { it.isLetter() }
            if (i < 0) low else low.substring(0, i) + low[i].titlecase() + low.substring(i + 1)
        }
        CaseChange.TITLE -> {
            val sb = StringBuilder(text.length)
            var start = true
            for (c in text.lowercase()) {
                sb.append(if (start && c.isLetter()) c.titlecase() else c.toString())
                // after a letter or digit, the word goes on; an apostrophe does not break it ("Don't")
                start = c in STARTS
            }
            sb.toString()
        }
    }

    /** TAG with RULE applied to the values of FIELDS in a file of FORMAT. */
    fun tag(format: Format, tag: Tag, fields: List<Field>, rule: Rule): Tag {
        var t = tag
        for (f in fields) {
            val old = Fields.get(format, t, f)
            if (old.isEmpty()) continue
            val new = old.map { rule.apply(it) }
            if (new != old) t = Fields.set(format, t, f, new.filter { it.isNotEmpty() })
        }
        return t
    }
}
