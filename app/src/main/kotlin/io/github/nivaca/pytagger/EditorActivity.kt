// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * El editor de etiquetas, de un archivo o de varios a la vez.
 *
 * Arriba, la portada (un toque abre su menú) y lo que es el archivo.
 * Debajo, los campos de siempre y, tras «Más campos», los demás. Un campo
 * puede tener varios valores, uno por renglón. Con varios archivos, un
 * campo que no es igual en todos queda vacío, con la nota «distintos: se
 * conservan», y solo se escribe si se cambia.
 *
 * Se abre desde la lista o desde otra app («Abrir con», «Compartir»). Las
 * etiquetas en bruto («Avanzado») solo con un archivo. Abierto con un
 * toque en la lista, las flechas de la barra pasan al archivo anterior o
 * al siguiente de ella, sin volver.
 */
package io.github.nivaca.pytagger

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.window.OnBackInvokedDispatcher

class EditorActivity : Activity() {
    companion object {
        const val EXTRA_URIS = "io.github.nivaca.pytagger.URIS"
        // the files of the list, and where the one opened is among them
        const val EXTRA_SIBLINGS = "io.github.nivaca.pytagger.SIBLINGS"
        const val EXTRA_INDEX = "io.github.nivaca.pytagger.INDEX"
        private const val PICK_IMAGE = 1
        private const val SAVE_IMAGE = 2
        private const val MENU_SAVE = 1
        private const val MENU_ADVANCED = 2
        private const val MENU_UNDO = 3
        private const val MENU_DISCARD = 4
        private const val MENU_PREVIOUS = 5
        private const val MENU_NEXT = 6
        // las imágenes más grandes no se aceptan (FLAC no admite bloques de más de 16 MB)
        private const val MAX_IMAGE = 16 * 1024 * 1024 - 1024
    }

    /** A file being edited: where it is, its name and size, the tags as read, and the tags as they are now. */
    class Open(val uri: Uri, val name: String, val size: Long, var file: TagFile, var tag: Tag)

    private var files = listOf<Open>()
    private lateinit var fieldsBox: LinearLayout
    private lateinit var cover: ImageView
    private lateinit var loading: View
    // the box of each field, and the text it showed when filled (to see what changed)
    private val boxes = LinkedHashMap<Field, EditText>()
    private val labels = HashMap<Field, TextView>()
    private val shown = HashMap<Field, String>()
    private var moreOpen = false
    // la imagen que espera a que se elija dónde guardarla
    private var pendingImage: Picture? = null
    private var busy = false
    // Los archivos de la lista, para pasar de uno a otro; vacía si no se abrió desde ella
    private var siblings = listOf<Uri>()
    private var index = -1

    val single: Boolean get() = files.size == 1

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.editor)
        setActionBar(findViewById(R.id.toolbar))
        actionBar?.setDisplayHomeAsUpEnabled(true)
        insets(findViewById(R.id.root))
        fieldsBox = findViewById(R.id.fields)
        cover = findViewById(R.id.cover)
        // la imagen se recorta a las esquinas redondeadas del marco
        cover.clipToOutline = true
        loading = findViewById(R.id.loading)
        cover.setOnClickListener { coverMenu(it) }
        findViewById<View>(R.id.cover_button).setOnClickListener { coverMenu(it) }
        // Atrás pregunta antes de perder lo cambiado (Android 13 y posteriores; antes, onBackPressed)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
        }
        @Suppress("DEPRECATION")
        siblings = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(EXTRA_SIBLINGS, Uri::class.java)
            else intent.getParcelableArrayListExtra(EXTRA_SIBLINGS)) ?: emptyList()
        index = intent.getIntExtra(EXTRA_INDEX, -1)
        if (index !in siblings.indices) { siblings = emptyList(); index = -1 }
        load(uris(intent))
    }

    /** The files INTENT asks for: from the list, "Open with" or "Share". */
    private fun uris(intent: Intent): List<Uri> {
        @Suppress("DEPRECATION")
        return when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
            else -> (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(EXTRA_URIS, Uri::class.java)
                else intent.getParcelableArrayListExtra(EXTRA_URIS)) ?: emptyList()
        }
    }

    private fun load(uris: List<Uri>) {
        if (uris.isEmpty()) { finish(); return }
        loading.visibility = View.VISIBLE
        Work.run({
            uris.map { uri ->
                val name = Docs.name(this, uri)
                name to runCatching {
                    val size = Docs.source(this, uri).use { it.size }
                    val f = Work.read(this, uri)
                    Open(uri, name, size, f, f.tag)
                }
            }
        }) { r ->
            loading.visibility = View.GONE
            val all = r.getOrElse { emptyList() }
            val errors = all.mapNotNull { (name, x) -> x.exceptionOrNull()?.let { "$name: " + Work.describe(this, it) } }
            files = all.mapNotNull { it.second.getOrNull() }
            if (errors.isNotEmpty()) {
                AlertDialog.Builder(this).setTitle(R.string.not_read).setMessage(errors.joinToString("\n\n"))
                    .setPositiveButton(android.R.string.ok, null)
                    .setOnDismissListener { if (files.isEmpty()) finish() }.show()
            }
            if (files.isNotEmpty()) build()
        }
    }

    // --- los campos

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** The text of FIELD in every file: its values one per line, or null if the files differ. */
    private fun common(field: Field): String? {
        val texts = files.map { f -> Fields.get(f.file.format, f.tag, field).joinToString("\n") }.distinct()
        return texts.singleOrNull()
    }

    /** The fields again, from the tags as they are now. */
    private fun build() {
        actionBar?.title = if (single) files[0].name else resources.getQuantityString(R.plurals.files, files.size, files.size)
        // «3 de 12»: dónde está en la lista
        actionBar?.subtitle = if (siblings.isNotEmpty()) getString(R.string.position, index + 1, siblings.size) else null
        findViewById<TextView>(R.id.file_name).apply {
            text = if (single) files[0].name else files.joinToString(", ") { it.name }
            // con varios archivos, dos líneas bastan: el título ya dice cuántos son
            maxLines = if (single) Int.MAX_VALUE else 2
            ellipsize = if (single) null else android.text.TextUtils.TruncateAt.END
        }
        findViewById<TextView>(R.id.file_info).text = if (single) {
            Text.info(this, files[0].file, files[0].size) + "\n" + files[0].file.version
        } else files.map { it.file.format.label }.distinct().joinToString(" · ")
        // Todo, salvo la cabecera (portada y archivo), se rehace
        while (fieldsBox.childCount > 1) fieldsBox.removeViewAt(1)
        boxes.clear()
        labels.clear()
        shown.clear()
        if (!single) note(getString(R.string.several_files_help))
        val basic = Field.entries.filter { it.basic }
        val more = Field.entries.filter { !it.basic }
        addFields(basic, fieldsBox)
        note(getString(R.string.values_help))
        // «Más campos»: se abren o se cierran con un toque
        val extra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toggle = TextView(this).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
            setPadding(0, dp(20), 0, dp(12))
            minHeight = dp(48)
            setOnClickListener {
                moreOpen = !moreOpen
                extra.visibility = if (moreOpen) View.VISIBLE else View.GONE
                text = (if (moreOpen) "▾  " else "▸  ") + getString(R.string.more_fields)
            }
            text = (if (moreOpen) "▾  " else "▸  ") + getString(R.string.more_fields)
        }
        fieldsBox.addView(toggle)
        addFields(more, extra)
        extra.visibility = if (moreOpen || more.any { (common(it) ?: "x").isNotEmpty() }) View.VISIBLE else View.GONE
        if (extra.visibility == View.VISIBLE) {
            moreOpen = true
            toggle.text = "▾  " + getString(R.string.more_fields)
        }
        fieldsBox.addView(extra)
        showCover()
        invalidateOptionsMenu()
    }

    private fun note(text: String) {
        fieldsBox.addView(TextView(this).apply {
            this.text = text
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            alpha = 0.7f
            setPadding(0, dp(12), 0, 0)
        })
    }

    private fun addFields(list: List<Field>, into: LinearLayout) {
        var i = 0
        while (i < list.size) {
            val f = list[i]
            // la pista y su total, o el disco y el suyo, en un renglón
            if (f == Field.TRACK || f == Field.DISC) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(field(f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(field(list[i + 1]), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(16) })
                into.addView(row)
                i += 2
                continue
            }
            into.addView(field(f))
            i++
        }
    }

    /** The label and box of FIELD. */
    private fun field(f: Field): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        val label = TextView(this).apply {
            text = Text.label(this@EditorActivity, f)
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
        }
        val accent = obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent)).let { a ->
            a.getColor(0, label.currentTextColor).also { a.recycle() }
        }
        label.setTextColor(accent)
        col.addView(label)
        val box: EditText = if (f == Field.GENRE) AutoCompleteTextView(this).apply {
            setAdapter(ArrayAdapter(this@EditorActivity, android.R.layout.simple_dropdown_item_1line, Genres.NAMES))
            threshold = 1
        } else EditText(this)
        val text = common(f)
        box.setText(text ?: "")
        if (text == null) box.hint = getString(R.string.different_values)
        box.inputType = when {
            f.paired || f == Field.BPM -> InputType.TYPE_CLASS_NUMBER
            f == Field.DATE -> InputType.TYPE_CLASS_TEXT
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        if (f == Field.DATE) box.hint = box.hint ?: getString(R.string.date_hint)
        if (f.multiline) box.minLines = 2
        box.gravity = Gravity.START or Gravity.TOP
        shown[f] = text ?: ""
        boxes[f] = box
        labels[f] = label
        // Un campo cambiado lleva su nombre en otro color, y un punto
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val changed = s.toString() != shown[f]
                label.text = Text.label(this@EditorActivity, f) + if (changed) "  •" else ""
                label.setTextColor(if (changed) getColor(R.color.changed) else accent)
            }
        })
        col.addView(box)
        return col
    }

    /** The values in the box of FIELD: one per line, or the whole text for a comment or lyrics. */
    private fun values(field: Field, text: String): List<String> =
        if (field.multiline) listOf(text.trimEnd()).filter { it.isNotEmpty() }
        else text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    /** The fields changed by hand, written into the tags of every file. */
    private fun commit() {
        for ((f, box) in boxes) {
            val text = box.text.toString()
            if (text == shown[f]) continue
            for (o in files) o.tag = Fields.set(o.file.format, o.tag, f, values(f, text))
            shown[f] = text
        }
    }

    private fun changed(): Boolean {
        if (boxes.any { (f, box) -> box.text.toString() != shown[f] }) return true
        return files.any { it.tag != it.file.tag }
    }

    // --- la portada

    private fun showCover() {
        val pics = files.map { o -> o.tag.pictures.firstOrNull { it.type == Picture.FRONT_COVER } ?: o.tag.pictures.firstOrNull() }
        val same = pics.distinct().size == 1
        val p = pics.first()
        if (same && p != null) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(p.data, 0, p.data.size, o)
            // a small copy, enough for the screen
            var sample = 1
            while (o.outWidth / sample > 512 || o.outHeight / sample > 512) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(p.data, 0, p.data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            if (bmp != null) cover.setImageBitmap(bmp) else cover.setImageResource(R.drawable.cover_empty)
            cover.contentDescription = Text.picture(this, p)
        } else {
            // sin portada (o distintas), una nota en su lugar
            cover.setImageResource(R.drawable.cover_empty)
            cover.contentDescription = getString(R.string.cover)
        }
        val text = findViewById<TextView>(R.id.cover_button)
        text.text = when {
            !same -> getString(R.string.cover_different)
            p == null -> getString(R.string.cover_none)
            else -> getString(R.string.cover_menu)
        }
    }

    private fun coverMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, R.string.cover_choose)
        val any = files.any { it.tag.pictures.isNotEmpty() }
        if (single && any) menu.menu.add(0, 2, 1, R.string.cover_save)
        if (any) menu.menu.add(0, 3, 2, R.string.cover_remove)
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png"))
                }, PICK_IMAGE)
                2 -> files[0].tag.pictures.let { pics -> saveImage(pics.firstOrNull { it.type == Picture.FRONT_COVER } ?: pics[0]) }
                3 -> {
                    for (o in files) o.tag = o.tag.copy(pictures = emptyList())
                    showCover()
                }
            }
            true
        }
        menu.show()
    }

    /** Asks where to save picture P, then saves it there. */
    fun saveImage(p: Picture) {
        pendingImage = p
        val ext = when (p.mime) { "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; else -> "jpg" }
        val base = files[0].name.substringBeforeLast('.')
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = p.mime.ifEmpty { "image/jpeg" }
            putExtra(Intent.EXTRA_TITLE, "$base.$ext")
        }, SAVE_IMAGE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            PICK_IMAGE -> Work.run({
                contentResolver.openInputStream(uri)!!.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(65536)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX_IMAGE) throw TagException(TagException.Kind.TOO_BIG, "image over 16 MB")
                    }
                    out.toByteArray()
                }
            }) { r ->
                r.onFailure { toast(Work.describe(this, it)) }
                r.onSuccess { bytes ->
                    // El tipo, por sus primeros bytes; si no se sabe, lo que dice Android
                    val mime = Picture.sniff(bytes).ifEmpty { contentResolver.getType(uri) ?: "image/jpeg" }
                    if (!mime.startsWith("image/")) { toast(getString(R.string.not_an_image)); return@run }
                    val p = Picture(Picture.FRONT_COVER, mime, "", bytes)
                    // la portada nueva sustituye a todas las imágenes
                    for (o in files) o.tag = o.tag.copy(pictures = listOf(p))
                    showCover()
                }
            }
            SAVE_IMAGE -> {
                val p = pendingImage ?: return
                Work.run({ contentResolver.openOutputStream(uri, "wt")!!.use { it.write(p.data) } }) { r ->
                    r.onFailure { toast(Work.describe(this, it)) }
                    r.onSuccess { toast(getString(R.string.image_saved)) }
                }
            }
        }
    }

    // --- guardar

    /** The jobs of the files whose tags changed. */
    private fun jobs(): List<Job> = files.filter { it.tag != it.file.tag }.map { Job(it.uri, it.name, it.file, it.tag) }

    /** Closes the keyboard, if it is open. */
    private fun hideKeyboard() {
        currentFocus?.let { v ->
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
            v.clearFocus()
        }
    }

    /** Saves, after asking; then AFTER (by default, the files are read again). */
    private fun save(after: () -> Unit = { reread() }) {
        if (busy) return
        // el teclado se cierra: lo que sigue es un diálogo
        hideKeyboard()
        commit()
        val jobs = jobs()
        if (jobs.isEmpty()) { toast(getString(R.string.nothing_to_save)); return }
        Batch.confirm(this, getString(R.string.confirm_title), summary(), R.string.save) {
            busy = true
            Batch.save(this, jobs) { busy = false; after() }
        }
    }

    /** What will change, in lines: each field with its old and new value (one file), or with how many files
     * change (several). */
    private fun summary(): List<String> {
        val diffs = files.map { Diffs.of(it.file.format, it.file.tag, it.tag) }
        val lines = mutableListOf<String>()
        fun quote(s: String) = if (s.isEmpty()) "—" else "«" + (if (s.length > 80) s.take(80) + "…" else s) + "»"
        for (field in Field.entries) {
            val changes = diffs.mapNotNull { d -> d.fields.firstOrNull { it.first == field } }
            if (changes.isEmpty()) continue
            val label = Text.label(this, field)
            lines += if (single) "$label: ${quote(changes[0].second)} → ${quote(changes[0].third)}"
            else "$label → ${quote(changes.map { it.third }.distinct().singleOrNull() ?: "…")} " +
                "(" + resources.getQuantityString(R.plurals.files, changes.size, changes.size) + ")"
        }
        val pics = diffs.map { it.pictures }.filter { it != PictureChange.NONE }
        if (pics.isNotEmpty()) lines += getString(R.string.cover) + ": " + getString(when (pics.first()) {
            PictureChange.REMOVED -> R.string.change_removed
            PictureChange.ADDED -> R.string.change_added
            else -> R.string.change_replaced
        }) + if (!single) " (" + resources.getQuantityString(R.plurals.files, pics.size, pics.size) + ")" else ""
        val others = diffs.sumOf { it.others }
        if (others > 0) lines += resources.getQuantityString(R.plurals.other_changes, others, others)
        return lines
    }

    /** After saving or undoing: the files read again. */
    private fun reread() {
        busy = false
        val uris = files.map { it.uri }
        files = emptyList()
        load(uris)
    }

    /** Goes to the file AT of the list; if something changed, asks first whether to save it. */
    private fun go(at: Int) {
        if (busy || at !in siblings.indices || files.isEmpty()) return
        // (el teclado era del archivo que se deja)
        hideKeyboard()
        fun move() {
            index = at
            files = emptyList()
            // las flechas se apagan mientras se lee el otro archivo
            invalidateOptionsMenu()
            load(listOf(siblings[at]))
        }
        if (!changed()) { move(); return }
        AlertDialog.Builder(this).setTitle(R.string.unsaved_title).setMessage(R.string.unsaved_move)
            .setPositiveButton(R.string.save) { _, _ -> save { move() } }
            .setNegativeButton(R.string.discard) { _, _ -> move() }
            .setNeutralButton(android.R.string.cancel, null).show()
    }

    // --- el menú

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // las flechas, solo si se vino de la lista
        if (siblings.isNotEmpty()) {
            menu.add(0, MENU_PREVIOUS, 0, R.string.previous).setIcon(R.drawable.ic_previous)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            menu.add(0, MENU_NEXT, 0, R.string.next).setIcon(R.drawable.ic_next)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        menu.add(0, MENU_SAVE, 0, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
        menu.add(0, MENU_ADVANCED, 1, R.string.advanced)
        menu.add(0, MENU_DISCARD, 2, R.string.discard_changes)
        menu.add(0, MENU_UNDO, 3, R.string.undo)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(MENU_ADVANCED)?.isVisible = single
        menu.findItem(MENU_SAVE)?.isEnabled = files.isNotEmpty()
        menu.findItem(MENU_UNDO)?.isEnabled = !Work.history(this).isEmpty()
        // Al principio o al final de la lista, la flecha se apaga (y se ve más tenue)
        for ((id, ok) in listOf(MENU_PREVIOUS to (index > 0), MENU_NEXT to (index in 0 until siblings.size - 1))) {
            menu.findItem(id)?.let { it.isEnabled = ok && files.isNotEmpty(); it.icon?.mutate()?.alpha = if (it.isEnabled) 255 else 90 }
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> leave()
            MENU_SAVE -> save()
            MENU_PREVIOUS -> go(index - 1)
            MENU_NEXT -> go(index + 1)
            MENU_ADVANCED -> if (single) {
                commit()
                Raw.show(this, files[0].file.format, files[0].tag) { t ->
                    files[0].tag = t
                    build()
                }
            }
            MENU_DISCARD -> {
                for (o in files) o.tag = o.file.tag
                build()
            }
            MENU_UNDO -> {
                if (changed()) toast(getString(R.string.undo_unsaved))
                else Batch.undo(this) { reread() }
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    /** Back: if something changed, asks before throwing it away. */
    private fun leave() {
        if (files.isEmpty() || !changed()) { finish(); return }
        AlertDialog.Builder(this).setTitle(R.string.unsaved_title).setMessage(R.string.unsaved_text)
            .setPositiveButton(R.string.save) { _, _ -> save() }
            .setNegativeButton(R.string.discard) { _, _ -> finish() }
            .setNeutralButton(android.R.string.cancel, null).show()
    }

    // Before Android 13 only
    @Deprecated("Deprecated in Java")
    @Suppress("GestureBackNavigation")
    override fun onBackPressed() = leave()
}
