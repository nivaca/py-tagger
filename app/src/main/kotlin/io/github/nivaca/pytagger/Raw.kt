// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las etiquetas en bruto («Avanzado»): todas las entradas del archivo con
 * su clave propia del formato (TIT2, TITLE, ©nam...), las imágenes y lo
 * que el programa guarda sin entender. Las entradas se cambian, se borran
 * o se añaden; las imágenes se guardan aparte o se borran; lo no entendido
 * solo se puede borrar. Nada se escribe hasta «Guardar» en el editor.
 */
package io.github.nivaca.pytagger

import android.app.AlertDialog
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

object Raw {
    private fun EditorActivity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Whether KEY can be written in FORMAT. */
    fun validKey(format: Format, key: String): Boolean = when (format) {
        // ID3: cuatro letras o cifras, y tras «:» la descripción (TXXX, COMM...)
        Format.MP3 -> Regex("^[A-Z][A-Z0-9]{3}(:.*)?$").matches(key) && key[0] in "TWCU" &&
            (key.length == 4 || key.substring(0, 4) in setOf("TXXX", "WXXX", "COMM", "USLT"))
        Format.MP4 -> (key.length == 4 && key.all { it.code in 0x20..0xFF } && key != "covr" && key != "----") ||
            Regex("^----:[^:]+:.+$").matches(key)
        else -> Vorbis.validKey(key) && !key.equals(Vorbis.PICTURE_KEY, ignoreCase = true)
    }

    /** An example key of FORMAT, for the box. */
    private fun example(format: Format): String = when (format) {
        Format.MP3 -> "TXXX:MOOD"
        Format.MP4 -> "----:com.apple.iTunes:MOOD"
        else -> "MOOD"
    }

    /** Shows the tags of TAG; DONE gets them as changed. */
    fun show(editor: EditorActivity, format: Format, tag: Tag, done: (Tag) -> Unit) {
        var t = tag
        // Una lista de lo que hay: entradas, imágenes y lo no entendido
        fun rows(): List<String> =
            t.items.map { it.key + " = " + it.value.replace('\n', '⏎').let { v -> if (v.length > 120) v.take(120) + "…" else v } } +
                t.pictures.map { "🖼 " + Text.picture(editor, it) } +
                t.opaque.map { "⧉ " + it.key + " · " + editor.getString(R.string.raw_kept, Text.size(editor, it.data.size.toLong())) }
        lateinit var dialog: AlertDialog
        val adapter = ArrayAdapter(editor, android.R.layout.simple_list_item_1, rows().toMutableList())
        fun refresh() {
            adapter.clear()
            adapter.addAll(rows())
            dialog.setTitle(editor.getString(R.string.advanced) + " · " + rows().size)
        }
        dialog = AlertDialog.Builder(editor).setTitle(editor.getString(R.string.advanced))
            .setAdapter(adapter, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> done(t) }
            .setNeutralButton(R.string.raw_add, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            refresh()
            // «Añadir» no cierra la lista
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                item(editor, format, null) { key, value -> t = t.copy(items = t.items + Item(key, value)); refresh() }
            }
            dialog.listView.setOnItemClickListener { _, _, position, _ ->
                val nItems = t.items.size
                val nPics = t.pictures.size
                when {
                    position < nItems -> {
                        val old = t.items[position]
                        item(editor, format, old) { key, value ->
                            val list = t.items.toMutableList()
                            if (key.isEmpty()) list.removeAt(position) else list[position] = Item(key, value, if (key == old.key) old.hint else 0)
                            t = t.copy(items = list)
                            refresh()
                        }
                    }
                    position < nItems + nPics -> {
                        val p = t.pictures[position - nItems]
                        AlertDialog.Builder(editor).setTitle(Text.picture(editor, p))
                            .setItems(arrayOf(editor.getString(R.string.cover_save), editor.getString(R.string.delete))) { _, which ->
                                if (which == 0) editor.saveImage(p)
                                else { t = t.copy(pictures = t.pictures.filterIndexed { i, _ -> i != position - nItems }); refresh() }
                            }.show()
                    }
                    else -> {
                        val i = position - nItems - nPics
                        AlertDialog.Builder(editor).setTitle(t.opaque[i].key).setMessage(R.string.raw_opaque_help)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                t = t.copy(opaque = t.opaque.filterIndexed { j, _ -> j != i }); refresh()
                            }
                            .setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
            }
        }
        dialog.show()
    }

    /** A dialog for one entry: its key and value. DONE gets them; an empty key means "delete". */
    private fun item(editor: EditorActivity, format: Format, old: Item?, done: (String, String) -> Unit) {
        val col = LinearLayout(editor).apply {
            orientation = LinearLayout.VERTICAL
            val pad = editor.dp(24)
            setPadding(pad, editor.dp(8), pad, 0)
        }
        col.addView(TextView(editor).apply { setText(R.string.raw_key) })
        val key = EditText(editor).apply {
            setSingleLine()
            setText(old?.key ?: "")
            hint = example(format)
            // (sin correcciones del teclado: una clave se escribe tal cual)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        col.addView(key)
        col.addView(TextView(editor).apply { setText(R.string.raw_value); setPadding(0, editor.dp(12), 0, 0) })
        val value = EditText(editor).apply {
            setText(old?.value ?: "")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 8
        }
        col.addView(value)
        // los números de MP4 (como «tmpo») tienen que seguir siendo números
        val numeric = format == Format.MP4 && old != null && old.hint > 0
        val b = AlertDialog.Builder(editor).setTitle(if (old == null) R.string.raw_add else R.string.raw_edit).setView(col)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (old != null) b.setNeutralButton(R.string.delete) { _, _ -> done("", "") }
        val d = b.create()
        d.setOnShowListener {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val k = key.text.toString().trim().let { if (format == Format.MP3 || format == Format.MP4) it else it.uppercase() }
                val v = value.text.toString()
                when {
                    !validKey(format, k) -> key.error = editor.getString(R.string.raw_bad_key, example(format))
                    v.isEmpty() -> value.error = editor.getString(R.string.raw_empty)
                    numeric && k == old?.key && v.trim().toLongOrNull() == null -> value.error = editor.getString(R.string.raw_number)
                    else -> { done(k, v); d.dismiss() }
                }
            }
        }
        d.show()
    }
}
