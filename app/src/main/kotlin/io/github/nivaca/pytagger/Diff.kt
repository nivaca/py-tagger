// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que cambia entre las etiquetas de antes y las nuevas, para mostrarlo
 * antes de guardar: cada campo con su valor viejo y el nuevo, si cambian
 * las imágenes, y cuántas de las demás etiquetas cambian.
 */
package io.github.nivaca.pytagger

/** How the pictures change. */
enum class PictureChange { NONE, ADDED, REPLACED, REMOVED }

/** The changes of one file: (field, old text, new text), the pictures, and how many other tags change. */
class Diff(val fields: List<Triple<Field, String, String>>, val pictures: PictureChange, val others: Int) {
    val empty: Boolean get() = fields.isEmpty() && pictures == PictureChange.NONE && others == 0
}

object Diffs {
    /** The values of a field as one line: several joined by " / ". */
    fun text(values: List<String>): String = values.joinToString(" / ")

    fun of(format: Format, before: Tag, after: Tag): Diff {
        val fields = mutableListOf<Triple<Field, String, String>>()
        for (field in Field.entries) {
            val old = text(Fields.get(format, before, field))
            val new = text(Fields.get(format, after, field))
            if (old != new) fields += Triple(field, old, new)
        }
        val pictures = when {
            before.pictures == after.pictures -> PictureChange.NONE
            after.pictures.isEmpty() -> PictureChange.REMOVED
            before.pictures.isEmpty() -> PictureChange.ADDED
            else -> PictureChange.REPLACED
        }
        // Lo demás: lo que queda sin los campos, comparado clave a clave
        fun rest(tag: Tag): Tag {
            var t = tag
            for (field in Field.entries) t = Fields.set(format, t, field, emptyList())
            return t
        }
        val a = rest(before)
        val b = rest(after)
        val keys = (a.items + b.items).map { it.key }.toSet()
        var others = keys.count { k -> a.items.filter { it.key == k } != b.items.filter { it.key == k } }
        others += (a.opaque.toSet() - b.opaque.toSet()).size + (b.opaque.toSet() - a.opaque.toSet()).size
        return Diff(fields, pictures, others)
    }
}
