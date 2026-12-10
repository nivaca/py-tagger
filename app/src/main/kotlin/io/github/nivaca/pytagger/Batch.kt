// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que se hace con varios archivos a la vez, desde la selección de la
 * lista: numerarlos (1 a N, en el orden de la lista), llenar sus campos
 * con su nombre según un patrón, y cambiarles el nombre según sus
 * etiquetas. También lo que comparten con el editor: la barra de progreso,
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
import android.widget.ScrollView
import android.widget.TextView

/** A dialog with a bar, while files are read or saved; it cannot be closed by hand. */
class Progress(activity: Activity, title: String, private val total: Int) {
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
        dialog = AlertDialog.Builder(activity).setTitle(title).setView(col).setCancelable(false).show()
        set(0)
    }

    fun set(n: Int) {
        bar.progress = n
        if (total > 1) text.text = "$n / $total"
    }

    fun done() = dialog.dismiss()
}

object Batch {
    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** A loaded file: where it is, its name and its tags. */
    class Loaded(val uri: Uri, val name: String, val file: TagFile)

    /**
     * Reads the tags of FILES in the background, with a bar; DONE gets the files that read (in their order).
     * Those that did not are told first.
     */
    fun load(activity: Activity, files: List<Entry>, done: (List<Loaded>) -> Unit) {
        val bar = Progress(activity, activity.getString(R.string.reading), files.size)
        Work.run({
            files.mapIndexed { i, e ->
                val r = runCatching { Loaded(e.uri, e.name, Work.read(activity, e.uri)) }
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

    fun number(activity: MainActivity, files: List<Entry>) {
        val n = files.size
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = activity.dp(24)
            setPadding(pad, activity.dp(8), pad, 0)
        }
        col.addView(TextView(activity).apply { text = activity.resources.getQuantityString(R.plurals.number_help, n, n) })
        val total = CheckBox(activity).apply { text = activity.getString(R.string.number_total, n); isChecked = true }
        col.addView(total)
        AlertDialog.Builder(activity).setTitle(R.string.action_number).setView(col)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                load(activity, files) { loaded ->
                    val jobs = loaded.mapIndexed { i, l ->
                        var t = Fields.set(l.file.format, l.file.tag, Field.TRACK, listOf((i + 1).toString()))
                        if (total.isChecked) t = Fields.set(l.file.format, t, Field.TRACK_TOTAL, listOf(loaded.size.toString()))
                        Job(l.uri, l.name, l.file, t)
                    }
                    val lines = jobs.mapIndexed { i, j -> "${i + 1}" + (if (total.isChecked) "/${loaded.size}" else "") + "   ${j.name}" }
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

    /** What PATTERN reads in NAME, as a line ("Track: 3 · Title: Song"), or why not. */
    private fun parsed(activity: Activity, pattern: String, name: String): String {
        val bad = Patterns.unknown(pattern)
        if (bad.isNotEmpty()) return activity.getString(R.string.pattern_unknown, bad.joinToString(", ") { "%$it%" })
        val m = Patterns.parse(pattern, name) ?: return activity.getString(R.string.pattern_no_match)
        return m.entries.joinToString(" · ") { (f, v) -> Text.label(activity, f) + ": " + v }
    }

    fun fromName(activity: MainActivity, files: List<Entry>) {
        val first = files.first().name
        patternDialog(activity, R.string.action_from_name, R.string.pattern_help, Prefs.get(activity).fromName,
            { p -> "$first\n→ " + parsed(activity, p, first) }) { pattern ->
            if (Patterns.unknown(pattern).isNotEmpty()) return@patternDialog
            Prefs.put(activity, Prefs.get(activity).copy(fromName = pattern))
            load(activity, files) { loaded ->
                val jobs = mutableListOf<Job>()
                val lines = mutableListOf<String>()
                for (l in loaded) {
                    val m = Patterns.parse(pattern, l.name)
                    if (m == null) { lines += "${l.name}\n   " + activity.getString(R.string.pattern_skipped); continue }
                    var t = l.file.tag
                    for ((f, v) in m) t = Fields.set(l.file.format, t, f, listOf(v))
                    jobs += Job(l.uri, l.name, l.file, t)
                    lines += "${l.name}\n   " + m.entries.joinToString(" · ") { (f, v) -> Text.label(activity, f) + ": " + v }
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
                // dos archivos no pueden quedar con el mismo nombre
                val taken = mutableSetOf<String>()
                for (l in loaded) {
                    val new = name(pattern, l)
                    if (new == null || !taken.add(new.lowercase())) {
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
}
