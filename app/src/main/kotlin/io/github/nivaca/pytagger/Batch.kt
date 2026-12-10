// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que se hace con varios archivos a la vez, desde la selección de la
 * lista: numerarlos (desde 1, u otro número, en cada carpeta, en el orden
 * de la lista; o solo poner los totales),
 * llenar sus campos con su nombre (y sus carpetas) según un patrón,
 * cambiarles el nombre según sus etiquetas, y buscar y reemplazar en sus
 * campos. Una carpeta elegida vale por todos los archivos que tiene
 * dentro, a cualquier profundidad.
 *
 * También lo que comparten con el editor: la barra de progreso,
 * la confirmación de lo que se va a escribir, el informe de lo que pasó y
 * «Deshacer».
 */
package io.github.nivaca.pytagger

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.text.Editable
import android.text.TextWatcher
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ArrayAdapter
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

/** A dialog with a bar, while files are read or saved. It cannot be closed by hand; with CANCEL, it has a button
 * that calls it. */
class Progress(activity: Activity, title: String, private val total: Int, cancel: (() -> Unit)? = null) {
    private val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = maxOf(1, total)
        isIndeterminate = total <= 1
    }
    private val text = TextView(activity)
    private val dialog: AlertDialog

    init {
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * activity.resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(bar)
            addView(text)
        }
        val b = AlertDialog.Builder(activity).setTitle(title).setView(col).setCancelable(false)
        if (cancel != null) b.setNegativeButton(android.R.string.cancel) { _, _ -> cancel() }
        dialog = b.show()
        set(0)
    }

    fun set(n: Int) {
        bar.progress = n
        if (total > 1) text.text = "$n / $total"
    }

    /** A line under the bar, when there is no total (how many files were found, say). */
    fun say(line: String) { text.text = line }

    fun done() = dialog.dismiss()
}

object Batch {
    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // Más archivos de una vez no caben en la memoria (sus portadas se leen con las etiquetas)
    const val MAX_FILES = 1000

    /** A loaded file: its entry in the list, and its tags. */
    class Loaded(val entry: Entry, val file: TagFile) {
        val uri: Uri get() = entry.uri
        val name: String get() = entry.name
    }

    /**
     * The audio files of the entries CHOSEN in TREE, folders replaced by every file under them; then THEN, with
     * them. A search through folders shows a bar that can be cancelled; too many files, or none, are told.
     */
    fun gather(activity: Activity, tree: Uri?, chosen: List<Entry>, then: (List<Entry>) -> Unit) {
        fun go(files: List<Entry>) = when {
            files.isEmpty() -> activity.toast(activity.getString(R.string.no_audio_in_folders))
            files.size > MAX_FILES -> AlertDialog.Builder(activity).setTitle(R.string.too_many_title)
                .setMessage(activity.getString(R.string.too_many_files, files.size, MAX_FILES))
                .setPositiveButton(android.R.string.ok, null).show()
            else -> then(files)
        }
        // Sin carpetas no hay nada que buscar
        if (tree == null || chosen.none { it.folder }) { go(chosen.filter { !it.folder }); return }
        // «Cancelar» lo pide desde la ventana; la búsqueda lo mira en su hilo
        val stopped = java.util.concurrent.atomic.AtomicBoolean(false)
        val bar = Progress(activity, activity.getString(R.string.gathering), 0) { stopped.set(true) }
        Work.run({
            Docs.files(activity, tree, chosen, { n ->
                Work.post { bar.say(activity.resources.getQuantityString(R.plurals.found, n, n)) }
            }) { stopped.get() }
        }) { r ->
            bar.done()
            if (stopped.get()) return@run
            r.onFailure { activity.toast(Work.describe(activity, it)) }
            r.onSuccess { go(it) }
        }
    }

    /**
     * Reads the tags of FILES in the background, with a bar; DONE gets the files that read (in their order).
     * Those that did not are told first.
     */
    fun load(activity: Activity, files: List<Entry>, done: (List<Loaded>) -> Unit) {
        val bar = Progress(activity, activity.getString(R.string.reading), files.size)
        Work.run({
            files.mapIndexed { i, e ->
                val r = runCatching { Loaded(e, Work.read(activity, e.uri)) }
                Work.post { bar.set(i + 1) }
                e.name to r
            }
        }) { result ->
            bar.done()
            val all = result.getOrElse { emptyList() }
            val errors = all.mapNotNull { (name, r) -> r.exceptionOrNull()?.let { name to Work.describe(activity, it) } }
            val loaded = all.mapNotNull { it.second.getOrNull() }
            if (errors.isEmpty()) done(loaded)
            else errorList(activity, activity.getString(R.string.not_read), errors) { if (loaded.isNotEmpty()) done(loaded) }
        }
    }

    /** LINES as the text of a dialog (which scrolls by itself), the longest lists cut. */
    private fun lines(activity: Activity, lines: List<String>): String =
        (if (lines.size > 300) lines.take(300) + activity.getString(R.string.and_more, lines.size - 300) else lines)
            .joinToString("\n")

    private fun errorList(activity: Activity, title: String, errors: List<Pair<String, String>>, after: () -> Unit) {
        AlertDialog.Builder(activity).setTitle(title)
            .setMessage(lines(activity, errors.map { (n, why) -> if (n.isEmpty()) why else "$n: $why" }))
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { after() }.show()
    }

    /** Asks before ACTION, with LINES telling what will change; without asking if the settings say so. */
    fun confirm(activity: Activity, title: String, lines: List<String>, button: Int, action: () -> Unit) {
        if (!Prefs.get(activity).confirm) { action(); return }
        AlertDialog.Builder(activity).setTitle(title).setMessage(lines(activity, lines))
            .setPositiveButton(button) { _, _ -> action() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** Saves JOBS with a bar, tells what happened, then AFTER. */
    fun save(activity: Activity, jobs: List<Job>, after: () -> Unit) {
        if (jobs.isEmpty()) { activity.toast(activity.getString(R.string.nothing_to_save)); after(); return }
        val settings = Prefs.get(activity)
        val bar = Progress(activity, activity.getString(R.string.saving), jobs.size)
        Work.run({ Work.save(activity, jobs, settings) { bar.set(it) } }) { r ->
            bar.done()
            r.onFailure { errorList(activity, activity.getString(R.string.not_saved), listOf("" to Work.describe(activity, it)), after) }
            r.onSuccess { report(activity, it, R.plurals.saved, after) }
        }
    }

    /** Tells how OUTCOME went: a short line if all went well, else the list of errors; then AFTER. */
    fun report(activity: Activity, outcome: Outcome, done: Int, after: () -> Unit) {
        val then = { if (outcome.datesLost > 0) dates(activity, outcome.datesLost, after) else after() }
        if (outcome.errors.isEmpty()) {
            activity.toast(activity.resources.getQuantityString(done, outcome.done, outcome.done))
            then()
        } else {
            val title = activity.resources.getQuantityString(done, outcome.done, outcome.done) + " · " +
                activity.resources.getQuantityString(R.plurals.failed, outcome.errors.size, outcome.errors.size)
            errorList(activity, title, outcome.errors, then)
        }
    }

    // Android no dejó poner la fecha de antes: se dice, y se ofrece el permiso o dejar de intentarlo
    private fun dates(activity: Activity, n: Int, after: () -> Unit) {
        val b = AlertDialog.Builder(activity).setTitle(R.string.dates_title)
            .setMessage(activity.resources.getQuantityString(R.plurals.dates_lost, n, n))
        // the permission exists from Android 11 on
        if (android.os.Build.VERSION.SDK_INT >= 30) b.setPositiveButton(R.string.dates_allow) { _, _ ->
            val intent = Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + activity.packageName))
            try { activity.startActivity(intent) } catch (_: Exception) {
                try { activity.startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: Exception) { }
            }
        }
        b.setNeutralButton(R.string.dates_stop) { _, _ -> Prefs.put(activity, Prefs.get(activity).copy(keepDates = false)) }
            .setNegativeButton(R.string.later, null)
            .setOnDismissListener { after() }.show()
    }

    /** Undoes the last save, after asking. */
    fun undo(activity: Activity, after: () -> Unit) {
        val n = Work.history(activity).count()
        if (n == 0) { activity.toast(activity.getString(R.string.nothing_to_undo)); return }
        AlertDialog.Builder(activity).setTitle(R.string.undo)
            .setMessage(activity.resources.getQuantityString(R.plurals.undo_question, n, n))
            .setPositiveButton(R.string.undo) { _, _ ->
                val bar = Progress(activity, activity.getString(R.string.undoing), 0)
                val settings = Prefs.get(activity)
                Work.run({ Work.undo(activity, settings) }) { r ->
                    bar.done()
                    r.onFailure { activity.toast(Work.describe(activity, it)) }
                    r.onSuccess { report(activity, it, R.plurals.undone, after) }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // --- numerar

    /** FILES grouped by the folder they are in, in the order each folder first comes. */
    fun byFolder(files: List<Entry>): List<List<Entry>> = files.groupBy { it.parent }.values.toList()

    // las opciones de la última vez, mientras la app siga abierta
    private var lastNumbering = Helpers.Numbering()

    fun number(activity: MainActivity, files: List<Entry>) {
        val n = files.size
        val folders = byFolder(files).size
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = activity.dp(24)
            setPadding(pad, activity.dp(8), pad, 0)
        }
        // Con varias carpetas, cada una se numera aparte: una carpeta, un disco
        col.addView(TextView(activity).apply {
            text = if (folders > 1) activity.resources.getQuantityString(R.plurals.number_help_folders, folders, n, folders)
            else activity.resources.getQuantityString(R.plurals.number_help, n, n)
        })
        // the first number, from 1 unless said otherwise
        val startRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        startRow.addView(TextView(activity).apply { setText(R.string.number_start) })
        val start = EditText(activity).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(lastNumbering.start.toString())
            minEms = 3
        }
        startRow.addView(start)
        col.addView(startRow)
        val pad = CheckBox(activity).apply { setText(R.string.number_pad); isChecked = lastNumbering.pad }
        col.addView(pad)
        val total = CheckBox(activity).apply {
            text = if (folders > 1) activity.getString(R.string.number_total_folders) else activity.getString(R.string.number_total, n)
            isChecked = lastNumbering.total
        }
        col.addView(total)
        // Solo los totales: los números se quedan como están
        val totalsOnly = CheckBox(activity).apply { setText(R.string.number_totals_only); isChecked = lastNumbering.totalsOnly }
        col.addView(totalsOnly)
        fun enable() {
            val numbers = !totalsOnly.isChecked
            start.isEnabled = numbers
            pad.isEnabled = numbers
            total.isEnabled = numbers
        }
        totalsOnly.setOnCheckedChangeListener { _, _ -> enable() }
        enable()
        AlertDialog.Builder(activity).setTitle(R.string.action_number).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val how = Helpers.Numbering(start.text.toString().toIntOrNull()?.coerceIn(0, 9999) ?: 1, pad.isChecked,
                    total.isChecked, totalsOnly.isChecked)
                lastNumbering = how
                load(activity, files) { loaded ->
                    val jobs = mutableListOf<Job>()
                    val lines = mutableListOf<String>()
                    val groups = loaded.groupBy { it.entry.parent }.values
                    for (group in groups) {
                        // the name of the folder, above its files
                        if (groups.size > 1) lines += "📁 " + (group[0].entry.dirs.lastOrNull() ?: "")
                        for ((i, l) in group.withIndex()) {
                            val t = Helpers.numbered(l.file.format, l.file.tag, how, i, group.size)
                            jobs += Job(l.uri, l.name, l.file, t)
                            val num = Fields.get(l.file.format, t, Field.TRACK).firstOrNull() ?: ""
                            val all = Fields.get(l.file.format, t, Field.TRACK_TOTAL).firstOrNull() ?: ""
                            lines += num + (if (all.isNotEmpty()) "/$all" else "") + "   ${l.name}"
                        }
                    }
                    confirm(activity, activity.getString(R.string.action_number), lines, R.string.save) {
                        save(activity, jobs) { activity.reload() }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    // --- patrones

    /** A dialog with a pattern box, the placeholders and a preview of the first file, made by PREVIEW. */
    private fun patternDialog(activity: Activity, title: Int, help: Int, initial: String, preview: (String) -> String,
                              ok: (String) -> Unit) {
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = activity.dp(24)
            setPadding(pad, activity.dp(8), pad, 0)
        }
        val box = EditText(activity).apply { setText(initial); setSingleLine(); setSelection(initial.length) }
        col.addView(box)
        col.addView(TextView(activity).apply {
            text = activity.getString(help) + "\n" + Patterns.PLACEHOLDERS.keys.joinToString("  ") { "%$it%" }
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            alpha = 0.75f
            setTextIsSelectable(true)
        })
        val shown = TextView(activity).apply { setPadding(0, activity.dp(12), 0, 0) }
        col.addView(shown)
        fun refresh() { shown.text = preview(box.text.toString()) }
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()
        AlertDialog.Builder(activity).setTitle(title).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ -> ok(box.text.toString()) }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** What PATTERN reads in file E, as a line ("Track: 3 · Title: Song"), or why not. */
    private fun parsed(activity: Activity, pattern: String, e: Entry): String {
        val bad = Patterns.unknown(pattern)
        if (bad.isNotEmpty()) return activity.getString(R.string.pattern_unknown, bad.joinToString(", ") { "%$it%" })
        val m = Patterns.parse(pattern, e.name, e.dirs) ?: return activity.getString(R.string.pattern_no_match)
        return m.entries.joinToString(" · ") { (f, v) -> Text.label(activity, f) + ": " + v }
    }

    fun fromName(activity: MainActivity, files: List<Entry>) {
        val first = files.first()
        // la vista previa muestra también las carpetas que lee el patrón
        patternDialog(activity, R.string.action_from_name, R.string.pattern_help, Prefs.get(activity).fromName,
            { p -> Patterns.subject(p, first.name, first.dirs) + "\n→ " + parsed(activity, p, first) }) { pattern ->
            if (Patterns.unknown(pattern).isNotEmpty()) return@patternDialog
            Prefs.put(activity, Prefs.get(activity).copy(fromName = pattern))
            load(activity, files) { loaded ->
                val jobs = mutableListOf<Job>()
                val lines = mutableListOf<String>()
                for (l in loaded) {
                    val shown = Patterns.subject(pattern, l.name, l.entry.dirs)
                    val m = Patterns.parse(pattern, l.name, l.entry.dirs)
                    if (m == null) { lines += "$shown\n   " + activity.getString(R.string.pattern_skipped); continue }
                    var t = l.file.tag
                    for ((f, v) in m) t = Fields.set(l.file.format, t, f, listOf(v))
                    jobs += Job(l.uri, l.name, l.file, t)
                    lines += "$shown\n   " + m.entries.joinToString(" · ") { (f, v) -> Text.label(activity, f) + ": " + v }
                }
                confirm(activity, activity.getString(R.string.action_from_name), lines, R.string.save) {
                    save(activity, jobs) { activity.reload() }
                }
            }
        }
    }

    fun toName(activity: MainActivity, files: List<Entry>) {
        load(activity, files) { loaded ->
            if (loaded.isEmpty()) return@load
            fun name(pattern: String, l: Loaded): String? =
                Patterns.format(pattern, l.name) { f -> Fields.get(l.file.format, l.file.tag, f).firstOrNull() ?: "" }
            val first = loaded.first()
            patternDialog(activity, R.string.action_to_name, R.string.pattern_help_name, Prefs.get(activity).toName, { p ->
                val bad = Patterns.unknown(p)
                if (bad.isNotEmpty()) activity.getString(R.string.pattern_unknown, bad.joinToString(", ") { "%$it%" })
                else first.name + "\n→ " + (name(p, first) ?: activity.getString(R.string.pattern_empty))
            }) { pattern ->
                if (Patterns.unknown(pattern).isNotEmpty()) return@patternDialog
                Prefs.put(activity, Prefs.get(activity).copy(toName = pattern))
                val renames = mutableListOf<Triple<Uri, String, String>>()
                val lines = mutableListOf<String>()
                // dos archivos de una misma carpeta no pueden quedar con el mismo nombre
                val taken = mutableSetOf<String>()
                for (l in loaded) {
                    val new = name(pattern, l)
                    if (new == null || !taken.add(l.entry.parent + "/" + new.lowercase())) {
                        lines += "${l.name}\n   " + activity.getString(R.string.pattern_empty)
                        continue
                    }
                    if (new != l.name) {
                        renames += Triple(l.uri, l.name, new)
                        lines += "${l.name}\n   → $new"
                    }
                }
                if (renames.isEmpty()) { activity.toast(activity.getString(R.string.nothing_to_rename)); return@patternDialog }
                confirm(activity, activity.getString(R.string.action_to_name), lines, R.string.rename) {
                    val bar = Progress(activity, activity.getString(R.string.renaming), renames.size)
                    Work.run({ Work.rename(activity, renames) { bar.set(it) } }) { r ->
                        bar.done()
                        r.onFailure { activity.toast(Work.describe(activity, it)) }
                        r.onSuccess { (outcome, _) -> report(activity, outcome, R.plurals.renamed) { activity.renamed() } }
                    }
                }
            }
        }
    }

    // --- buscar y reemplazar

    // lo último que se pidió, para la próxima vez (mientras la app siga abierta)
    private var lastRule = Rule("", "")
    private var lastField = 0

    fun replace(activity: MainActivity, files: List<Entry>) {
        load(activity, files) { loaded ->
            if (loaded.isNotEmpty()) replaceDialog(activity, loaded)
        }
    }

    private fun replaceDialog(activity: MainActivity, loaded: List<Loaded>) {
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = activity.dp(24)
            setPadding(pad, activity.dp(8), pad, 0)
        }
        fun small(text: Int) = TextView(activity).apply {
            setText(text)
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            setPadding(0, activity.dp(10), 0, 0)
        }
        // En qué campos: todos los de texto, o uno
        col.addView(small(R.string.replace_in))
        val fieldChoices = listOf(activity.getString(R.string.replace_all_fields)) + Field.entries.map { Text.label(activity, it) }
        val fields = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, fieldChoices)
            setSelection(lastField)
        }
        col.addView(fields)
        val find = EditText(activity).apply { hint = activity.getString(R.string.replace_find); setSingleLine(); setText(lastRule.find) }
        val with = EditText(activity).apply { hint = activity.getString(R.string.replace_with); setSingleLine(); setText(lastRule.with) }
        col.addView(find)
        col.addView(with)
        val matchCase = CheckBox(activity).apply { setText(R.string.replace_match_case); isChecked = lastRule.matchCase }
        val regex = CheckBox(activity).apply { setText(R.string.replace_regex); isChecked = lastRule.regex }
        col.addView(matchCase)
        col.addView(regex)
        // then, the case
        col.addView(small(R.string.replace_case))
        val case = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                activity.resources.getStringArray(R.array.case_changes))
            setSelection(lastRule.case.ordinal)
        }
        col.addView(case)
        val preview = TextView(activity).apply { setPadding(0, activity.dp(12), 0, 0) }
        col.addView(preview)

        fun rule() = Rule(find.text.toString(), with.text.toString(), matchCase.isChecked, regex.isChecked,
            CaseChange.entries[case.selectedItemPosition])
        fun chosenFields() = if (fields.selectedItemPosition == 0) Replace.TEXT_FIELDS
            else listOf(Field.entries[fields.selectedItemPosition - 1])
        // Lo que cambia en cada archivo: sus etiquetas nuevas, o null si nada cambia
        fun results(r: Rule): List<Pair<Loaded, Tag>> = loaded.mapNotNull { l ->
            val t = Replace.tag(l.file.format, l.file.tag, chosenFields(), r)
            if (t == l.file.tag) null else l to t
        }
        fun change(l: Loaded, t: Tag): List<String> = Diffs.of(l.file.format, l.file.tag, t).fields.map { (f, old, new) ->
            Text.label(activity, f) + ": «" + old + "» → «" + new + "»"
        }
        fun refresh() {
            val r = rule()
            preview.text = try {
                r.check()
                val found = results(r)
                if (found.isEmpty()) activity.getString(R.string.replace_nothing)
                else activity.resources.getQuantityString(R.plurals.replace_count, found.size, found.size) + "\n" +
                    found.take(3).joinToString("\n") { (l, t) -> l.name + "\n   " + change(l, t).joinToString("\n   ") }
            } catch (e: java.util.regex.PatternSyntaxException) {
                activity.getString(R.string.replace_bad_regex, e.description)
            }
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        }
        find.addTextChangedListener(watcher)
        with.addTextChangedListener(watcher)
        matchCase.setOnCheckedChangeListener { _, _ -> refresh() }
        regex.setOnCheckedChangeListener { _, _ -> refresh() }
        val selected = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, i: Int, id: Long) = refresh()
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        fields.onItemSelectedListener = selected
        case.onItemSelectedListener = selected
        refresh()

        AlertDialog.Builder(activity).setTitle(R.string.action_replace).setView(ScrollView(activity).apply { addView(col) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val r = rule()
                lastRule = r
                lastField = fields.selectedItemPosition
                val found = try { r.check(); results(r) } catch (_: java.util.regex.PatternSyntaxException) { return@setPositiveButton }
                if (found.isEmpty()) { activity.toast(activity.getString(R.string.nothing_to_save)); return@setPositiveButton }
                val jobs = found.map { (l, t) -> Job(l.uri, l.name, l.file, t) }
                val lines = found.map { (l, t) -> l.name + "\n   " + change(l, t).joinToString("\n   ") }
                confirm(activity, activity.getString(R.string.action_replace), lines, R.string.save) {
                    save(activity, jobs) { activity.reload() }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
