// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Más acciones sobre la selección, cuyas ideas vienen de Kid3: copiar las
 * etiquetas de un archivo y pegarlas en otros, llenar campos a partir de
 * otros campos, poner los títulos de una lista de pistas pegada como
 * texto, cambiar el nombre de las carpetas según las etiquetas de sus
 * archivos, y escribir una lista de reproducción (.m3u).
 *
 * Todo pasa por lo mismo que lo demás: leer los archivos, mostrar lo que
 * cambia, confirmar, guardar (o cambiar nombres) y poder deshacerlo. La
 * lista de reproducción es un archivo nuevo y no se deshace.
 */
package io.github.nivaca.pytagger

import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

object Actions {
    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // --- piezas de los diálogos

    /** A column for the body of a dialog, with its usual margins. */
    private fun column(activity: MainActivity) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val pad = activity.dp(24)
        setPadding(pad, activity.dp(8), pad, 0)
    }

    /** A small label over a control. */
    private fun small(activity: MainActivity, text: String) = TextView(activity).apply {
        this.text = text
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
        setPadding(0, activity.dp(10), 0, 0)
    }

    /** A line for the preview, under the controls. */
    private fun previewView(activity: MainActivity) = TextView(activity).apply { setPadding(0, activity.dp(12), 0, 0) }

    // Cualquier cambio en un control vuelve a hacer la vista previa
    private fun watch(refresh: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = refresh()
    }

    private fun picked(refresh: () -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) = refresh()
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }

    /** The changes from BEFORE to AFTER in a file, one line each ("Title: «a» → «b»", "Cover: added"). */
    fun changes(activity: Context, format: Format, before: Tag, after: Tag): List<String> {
        val d = Diffs.of(format, before, after)
        val out = d.fields.map { (f, old, new) -> Text.label(activity, f) + ": «" + old + "» → «" + new + "»" }
        val pics = when (d.pictures) {
            PictureChange.NONE -> null
            PictureChange.ADDED -> R.string.change_added
            PictureChange.REPLACED -> R.string.change_replaced
            PictureChange.REMOVED -> R.string.change_removed
        }
        return if (pics == null) out else out + (activity.getString(R.string.cover) + ": " + activity.getString(pics))
    }

    /** The preview of RESULTS (each file with its new tags): how many change, and the first three. */
    private fun preview(activity: MainActivity, results: List<Pair<Batch.Loaded, Tag>>): String =
        if (results.isEmpty()) activity.getString(R.string.nothing_changes)
        else activity.resources.getQuantityString(R.plurals.files_change, results.size, results.size) + "\n" +
            results.take(3).joinToString("\n") { (l, t) ->
                l.name + "\n   " + changes(activity, l.file.format, l.file.tag, t).joinToString("\n   ")
            }

    /** Confirms and saves RESULTS, then lists the folder again. */
    private fun commit(activity: MainActivity, title: Int, results: List<Pair<Batch.Loaded, Tag>>) {
        if (results.isEmpty()) { activity.toast(activity.getString(R.string.nothing_to_save)); return }
        val jobs = results.map { (l, t) -> Job(l.uri, l.name, l.file, t) }
        val lines = results.map { (l, t) -> l.name + "\n   " + changes(activity, l.file.format, l.file.tag, t).joinToString("\n   ") }
        Batch.confirm(activity, activity.getString(title), lines, R.string.save) {
            Batch.save(activity, jobs) { activity.reload() }
        }
    }

    // --- copiar y pegar

    /** Tags copied from a file: the values of each field it has, and its pictures. */
    class Clip(val from: String, val values: Map<Field, List<String>>, val pictures: List<Picture>)

    // lo copiado, mientras la app siga abierta
    var clip: Clip? = null
        private set

    // lo que no suele ir igual en todos los archivos de un álbum, y no se marca de entrada
    private val OWN = setOf(Field.TITLE, Field.TRACK, Field.ISRC, Field.LYRICS)

    fun copy(activity: MainActivity, file: Entry) {
        Batch.load(activity, listOf(file)) { loaded ->
            val l = loaded.firstOrNull() ?: return@load
            val values = Field.entries.associateWith { Fields.get(l.file.format, l.file.tag, it) }
                .filterValues { v -> v.any { it.isNotBlank() } }
            if (values.isEmpty() && l.file.tag.pictures.isEmpty()) {
                activity.toast(activity.getString(R.string.copy_nothing)); return@load
            }
            clip = Clip(l.name, values, l.file.tag.pictures)
            activity.toast(activity.getString(R.string.copied, l.name))
        }
    }

    fun paste(activity: MainActivity, files: List<Entry>) {
        val c = clip ?: return
        val col = column(activity)
        col.addView(TextView(activity).apply { text = activity.getString(R.string.paste_help, c.from) })
        // one box for each field copied, with its value
        val boxes = c.values.map { (f, v) ->
            f to CheckBox(activity).apply {
                text = Text.label(activity, f) + ": " + Diffs.text(v).let { if (it.length > 60) it.take(60) + "…" else it }
                isChecked = f !in OWN
            }
        }
        boxes.forEach { col.addView(it.second) }
        val cover = CheckBox(activity).apply { setText(R.string.cover); isChecked = true }
        if (c.pictures.isNotEmpty()) col.addView(cover)
        AlertDialog.Builder(activity).setTitle(R.string.action_paste)
            .setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val chosen = boxes.filter { it.second.isChecked }.map { it.first }
                val pictures = c.pictures.isNotEmpty() && cover.isChecked
                if (chosen.isEmpty() && !pictures) return@setPositiveButton
                Batch.load(activity, files) { loaded ->
                    val results = loaded.mapNotNull { l ->
                        var t = l.file.tag
                        for (f in chosen) t = Fields.set(l.file.format, t, f, c.values.getValue(f))
                        if (pictures) t = t.copy(pictures = c.pictures)
                        if (t == l.file.tag) null else l to t
                    }
                    commit(activity, R.string.action_paste, results)
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // --- campos a partir de otros

    // lo último que se escribió a mano, mientras la app siga abierta
    private var lastFrom = "%title%"
    private var lastReads = "%track% - %title%"
    private var lastPreset = 0

    fun fill(activity: MainActivity, files: List<Entry>) {
        Batch.load(activity, files) { loaded -> if (loaded.isNotEmpty()) fillDialog(activity, loaded) }
    }

    private fun fillDialog(activity: MainActivity, loaded: List<Batch.Loaded>) {
        val col = column(activity)
        val presets = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                activity.resources.getStringArray(R.array.fill_presets))
            setSelection(lastPreset)
        }
        col.addView(presets)
        // what the chosen way does, in a line
        val note = TextView(activity).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            alpha = 0.75f
        }
        col.addView(note)
        // Las cajas, solo para la manera propia
        val own = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        own.addView(small(activity, activity.getString(R.string.fill_from)))
        val from = EditText(activity).apply { setSingleLine(); setText(lastFrom) }
        own.addView(from)
        own.addView(small(activity, activity.getString(R.string.fill_reads)))
        val reads = EditText(activity).apply { setSingleLine(); setText(lastReads) }
        own.addView(reads)
        own.addView(TextView(activity).apply {
            text = activity.getString(R.string.fill_help) + "\n" +
                Patterns.PLACEHOLDERS.keys.filter { it != "ignore" }.joinToString("  ") { "%$it%" }
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            alpha = 0.75f
            setTextIsSelectable(true)
        })
        col.addView(own)
        val onlyEmpty = CheckBox(activity).apply { setText(R.string.fill_only_empty) }
        col.addView(onlyEmpty)
        val shown = previewView(activity)
        col.addView(shown)

        val custom = Helpers.PRESETS.size
        fun way(): Helpers.Fill? = if (presets.selectedItemPosition < custom) Helpers.PRESETS[presets.selectedItemPosition]
            else Helpers.Fill(from.text.toString(), listOf(reads.text.toString()))
                .takeIf { Patterns.unknown(it.from).isEmpty() && Patterns.unknown(it.reads[0]).isEmpty() }
        fun results(): List<Pair<Batch.Loaded, Tag>> {
            val w = way() ?: return emptyList()
            return loaded.mapNotNull { l ->
                val t = Helpers.fill(l.file.format, l.file.tag, w, onlyEmpty.isChecked)
                if (t == l.file.tag) null else l to t
            }
        }
        fun refresh() {
            own.visibility = if (presets.selectedItemPosition == custom) View.VISIBLE else View.GONE
            note.text = activity.resources.getStringArray(R.array.fill_notes)[presets.selectedItemPosition]
            note.visibility = if (note.text.isEmpty()) View.GONE else View.VISIBLE
            val bad = Patterns.unknown(from.text.toString()) + Patterns.unknown(reads.text.toString())
            shown.text = if (presets.selectedItemPosition == custom && bad.isNotEmpty())
                activity.getString(R.string.pattern_unknown, bad.joinToString(", ") { "%$it%" })
            else preview(activity, results())
        }
        from.addTextChangedListener(watch(::refresh))
        reads.addTextChangedListener(watch(::refresh))
        onlyEmpty.setOnCheckedChangeListener { _, _ -> refresh() }
        presets.onItemSelectedListener = picked(::refresh)
        refresh()

        AlertDialog.Builder(activity).setTitle(R.string.action_fill).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lastPreset = presets.selectedItemPosition
                lastFrom = from.text.toString()
                lastReads = reads.text.toString()
                commit(activity, R.string.action_fill, results())
            }
            .setNegativeButton(android.R.string.cancel, null).show()
            // un toque fuera no lo cierra: lo escrito no se pierde
            .setCanceledOnTouchOutside(false)
    }

    // --- una lista de pistas

    fun trackList(activity: MainActivity, files: List<Entry>) {
        Batch.load(activity, files) { loaded -> if (loaded.isNotEmpty()) trackListDialog(activity, loaded) }
    }

    private fun trackListDialog(activity: MainActivity, loaded: List<Batch.Loaded>) {
        val col = column(activity)
        col.addView(TextView(activity).apply {
            text = activity.resources.getQuantityString(R.plurals.tracks_help, loaded.size, loaded.size)
        })
        val box = EditText(activity).apply {
            hint = activity.getString(R.string.tracks_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 5
            maxLines = 10
            gravity = android.view.Gravity.TOP
        }
        col.addView(box)
        val clean = CheckBox(activity).apply { setText(R.string.tracks_clean); isChecked = true }
        col.addView(clean)
        val shown = previewView(activity)
        col.addView(shown)

        // los títulos van a los archivos en su orden; lo que sobre de uno u otro lado se deja
        fun results(): List<Pair<Batch.Loaded, Tag>> {
            val titles = Helpers.titles(box.text.toString(), clean.isChecked)
            return loaded.zip(titles).mapNotNull { (l, title) ->
                val t = Fields.set(l.file.format, l.file.tag, Field.TITLE, listOf(title))
                if (t == l.file.tag) null else l to t
            }
        }
        fun refresh() {
            val n = Helpers.titles(box.text.toString(), clean.isChecked).size
            // Si no cuadran, se avisa antes de la vista previa
            val count = if (n == 0 || n == loaded.size) ""
                else activity.resources.getQuantityString(R.plurals.tracks_mismatch, n, n, loaded.size) + "\n"
            shown.text = if (n == 0) "" else count + preview(activity, results())
        }
        box.addTextChangedListener(watch(::refresh))
        clean.setOnCheckedChangeListener { _, _ -> refresh() }
        refresh()

        AlertDialog.Builder(activity).setTitle(R.string.action_tracks).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ -> commit(activity, R.string.action_tracks, results()) }
            .setNegativeButton(android.R.string.cancel, null).show()
            .setCanceledOnTouchOutside(false)
    }

    // --- el nombre de las carpetas

    /** A folder, and the tags of the files in it (pictures left out). */
    private class Album(val entry: Entry, val tags: List<Pair<Format, Tag>>)

    fun renameFolders(activity: MainActivity, tree: Uri, folders: List<Entry>, siblings: List<Entry>) {
        // Primero, las etiquetas de lo que hay en cada carpeta, en segundo plano
        val stopped = java.util.concurrent.atomic.AtomicBoolean(false)
        val bar = Progress(activity, activity.getString(R.string.reading), 0) { stopped.set(true) }
        Work.run({
            var count = 0
            folders.map { folder ->
                val files = Docs.files(activity, tree, listOf(folder), stop = { stopped.get() }).take(Batch.MAX_FILES)
                val tags = files.mapNotNull { e ->
                    if (stopped.get()) return@mapNotNull null
                    val r = runCatching { Work.read(activity, e.uri) }.getOrNull()
                    count++
                    Work.post { bar.say(activity.resources.getQuantityString(R.plurals.read_count, count, count)) }
                    r?.let { it.format to it.tag.copy(pictures = emptyList()) }
                }
                Album(folder, tags)
            }
        }) { r ->
            bar.done()
            if (stopped.get()) return@run
            r.onFailure { activity.toast(Work.describe(activity, it)) }
            r.onSuccess { albums -> folderDialog(activity, albums, siblings) }
        }
    }

    private fun folderDialog(activity: MainActivity, albums: List<Album>, siblings: List<Entry>) {
        val col = column(activity)
        val box = EditText(activity).apply {
            val p = Prefs.get(activity).folderName
            setSingleLine(); setText(p); setSelection(p.length)
        }
        col.addView(box)
        col.addView(TextView(activity).apply {
            text = activity.getString(R.string.folder_help) + "\n" +
                (Patterns.PLACEHOLDERS.keys.filter { it != "ignore" } + "folder").joinToString("  ") { "%$it%" }
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            alpha = 0.75f
            setTextIsSelectable(true)
        })
        val shown = previewView(activity)
        col.addView(shown)
        fun bad(p: String) = Patterns.unknown(p).filter { it != "folder" }
        fun name(p: String, a: Album) = Helpers.folderName(p, a.entry.name, a.tags)
        fun refresh() {
            val p = box.text.toString()
            val a = albums.first()
            shown.text = if (bad(p).isNotEmpty()) activity.getString(R.string.pattern_unknown, bad(p).joinToString(", ") { "%$it%" })
                else a.entry.name + "\n→ " + (name(p, a) ?: activity.getString(R.string.pattern_empty))
        }
        box.addTextChangedListener(watch(::refresh))
        refresh()

        AlertDialog.Builder(activity).setTitle(R.string.action_rename_folders).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val p = box.text.toString()
                if (bad(p).isNotEmpty()) return@setPositiveButton
                Prefs.put(activity, Prefs.get(activity).copy(folderName = p))
                val renames = mutableListOf<Triple<Uri, String, String>>()
                val lines = mutableListOf<String>()
                // two folders may not end with the same name, nor take that of another one here
                val taken = siblings.filter { s -> albums.none { it.entry.id == s.id } }.map { it.name.lowercase() }.toMutableSet()
                for (a in albums) {
                    val new = name(p, a)
                    when {
                        new == null -> lines += a.entry.name + "\n   " + activity.getString(R.string.pattern_empty)
                        new == a.entry.name -> taken += new.lowercase()
                        !taken.add(new.lowercase()) -> lines += a.entry.name + "\n   " + activity.getString(R.string.folder_taken, new)
                        else -> {
                            renames += Triple(a.entry.uri, a.entry.name, new)
                            lines += a.entry.name + "\n   → " + new
                        }
                    }
                }
                if (renames.isEmpty()) { activity.toast(activity.getString(R.string.nothing_to_rename)); return@setPositiveButton }
                Batch.confirm(activity, activity.getString(R.string.action_rename_folders), lines, R.string.rename) {
                    val bar = Progress(activity, activity.getString(R.string.renaming), renames.size)
                    Work.run({ Work.rename(activity, renames) { bar.set(it) } }) { r ->
                        bar.done()
                        r.onFailure { activity.toast(Work.describe(activity, it)) }
                        r.onSuccess { (outcome, _) -> Batch.report(activity, outcome, R.plurals.renamed) { activity.renamed() } }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // --- listas de reproducción

    /** Writes a playlist of FILES in folder HERE (whose names from the top are DIRS) of TREE, after asking its name. */
    fun playlist(activity: MainActivity, tree: Uri, here: String, dirs: List<String>, files: List<Entry>) {
        val col = column(activity)
        col.addView(TextView(activity).apply {
            text = activity.resources.getQuantityString(R.plurals.playlist_help, files.size, files.size, Docs.folderName(here))
        })
        val start = Docs.folderName(here).takeIf { it != "/" } ?: "playlist"
        val box = EditText(activity).apply { setSingleLine(); setText(start); selectAll() }
        col.addView(box)
        AlertDialog.Builder(activity).setTitle(R.string.action_playlist).setView(col)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val base = Patterns.safe(box.text.toString().trim().removeSuffix(".m3u")).trim().ifEmpty { start }
                val name = "$base.m3u"
                Batch.load(activity, files) { loaded ->
                    if (loaded.isEmpty()) return@load
                    val tracks = loaded.map { l ->
                        Helpers.Track(Helpers.relative(dirs, l.entry.dirs, l.name),
                            l.file.info?.seconds?.let { Math.round(it).toInt() } ?: -1,
                            Helpers.shown(l.file.format, l.file.tag, l.name))
                    }
                    val write = {
                        Work.run({ Docs.writeText(activity, tree, here, name, "audio/x-mpegurl", Helpers.m3u(tracks)) }) { r ->
                            r.onFailure { activity.toast(Work.describe(activity, it)) }
                            r.onSuccess {
                                activity.toast(activity.resources.getQuantityString(R.plurals.playlist_written, tracks.size, name, tracks.size))
                            }
                        }
                    }
                    // Si ya hay una con ese nombre, se pregunta antes de escribir encima
                    Work.run({ Docs.child(activity, tree, here, name) }) { r ->
                        if (r.getOrNull() == null) write()
                        else AlertDialog.Builder(activity).setTitle(R.string.action_playlist)
                            .setMessage(activity.getString(R.string.playlist_exists, name))
                            .setPositiveButton(R.string.replace) { _, _ -> write() }
                            .setNegativeButton(android.R.string.cancel, null).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
