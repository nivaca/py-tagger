// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La ventana principal: la carpeta elegida, con sus subcarpetas y sus
 * archivos de audio. Un toque en una carpeta entra en ella; la flecha de la
 * barra (o Atrás) sube una, y un toque en una carpeta de la ruta salta a
 * ella. Un toque en un archivo lo abre en el editor.
 * Mantener pulsado un archivo o una carpeta empieza la selección, para
 * editar varios juntos, numerarlos, pasar del nombre a las etiquetas y al
 * revés, buscar y reemplazar, llenar campos con otros, poner una lista de
 * pistas, copiar y pegar etiquetas, cambiar el nombre de carpetas o hacer
 * una lista de reproducción. Una carpeta elegida vale por todo el audio
 * que tiene dentro, a cualquier profundidad.
 *
 * Bajo cada nombre va lo que dicen sus etiquetas (artista y título), que
 * se leen poco a poco, sin detener la ventana. La lista se puede filtrar
 * (por el nombre o por esas etiquetas, o por lo que les falta) y ordenar.
 */
package io.github.nivaca.pytagger

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.SearchView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val PICK_FOLDER = 1
        private const val EDIT = 2
        private const val MENU_FOLDER = 1
        private const val MENU_UNDO = 2
        private const val MENU_SETTINGS = 3
        private const val MENU_LICENCES = 4
        private const val MENU_ABOUT = 5
        private const val MENU_HELP = 6
        private const val MENU_SEARCH = 7
        private const val MENU_SORT = 8
        private const val MENU_SHOW = 9
        // las acciones de la selección
        private const val ACT_EDIT = 11
        private const val ACT_NUMBER = 12
        private const val ACT_FROM_NAME = 13
        private const val ACT_TO_NAME = 14
        private const val ACT_ALL = 15
        private const val ACT_REPLACE = 16
        private const val ACT_FILL = 17
        private const val ACT_TRACKS = 18
        private const val ACT_COPY = 19
        private const val ACT_PASTE = 20
        private const val ACT_RENAME_FOLDERS = 21
        private const val ACT_PLAYLIST = 22
        // los órdenes de la lista, como en R.array.sorts
        private const val SORT_NAME = 0
        private const val SORT_TITLE = 1
        private const val SORT_ARTIST = 2
        private const val SORT_TRACK = 3
        private const val SORT_DATE = 4
        // what the list shows, as in R.array.shows
        private const val SHOW_ALL = 0
        private const val SHOW_INCOMPLETE = 1
        private const val SHOW_NO_COVER = 2
    }

    /** What the tags of a file say: the line under its name, what the list is sorted by, and whether it lacks some
     * field or a cover (for the filters). */
    class Summary(val text: String, val title: String = "", val artist: String = "", val track: Int = Int.MAX_VALUE,
                  val incomplete: Boolean = false, val cover: Boolean = true)

    private lateinit var prefs: SharedPreferences
    private lateinit var list: ListView
    private lateinit var pathText: TextView
    private lateinit var empty: View
    private lateinit var emptyText: TextView

    // the chosen tree, and the folders from its root down to the one shown
    private var tree: Uri? = null
    private val stack = mutableListOf<String>()
    // everything in the folder, and what the list shows of it (filtered and sorted)
    private var all = listOf<Entry>()
    private var entries = listOf<Entry>()
    private var query = ""
    private var sort = SORT_NAME
    private var showing = SHOW_ALL
    private var searchItem: MenuItem? = null
    // lo que dicen las etiquetas de cada archivo, por URI y fecha, según se van leyendo
    private val summaries = HashMap<String, Summary>()
    private val handler = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor()
    // each listing has its number, so that the summaries of an old one are dropped
    private var generation = 0
    private var mode: ActionMode? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        sort = prefs.getInt("sort", SORT_NAME).coerceIn(SORT_NAME, SORT_DATE)
        setContentView(R.layout.main)
        setActionBar(findViewById(R.id.toolbar))
        // De borde a borde (obligatorio desde Android 15): nada queda bajo las barras del sistema
        insets(findViewById(R.id.root))
        list = findViewById(R.id.list)
        pathText = findViewById(R.id.path)
        empty = findViewById(R.id.empty)
        emptyText = findViewById(R.id.empty_text)
        findViewById<View>(R.id.choose).setOnClickListener { pickFolder() }
        // las carpetas de la ruta se tocan como enlaces
        pathText.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> open(entries[position]) }
        list.choiceMode = ListView.CHOICE_MODE_MULTIPLE_MODAL
        list.setMultiChoiceModeListener(selection)

        tree = prefs.getString("tree", null)?.let { Uri.parse(it) }?.takeIf { hasPermission(it) }
        val saved = prefs.getString("stack", null)
        if (tree != null) {
            stack.clear()
            try {
                val a = JSONArray(saved ?: "[]")
                for (i in 0 until a.length()) stack += a.getString(i)
            } catch (_: Exception) {}
            if (stack.isEmpty()) stack += DocumentsContract.getTreeDocumentId(tree)
        }
        reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        reader.shutdownNow()
    }

    // --- la carpeta

    private fun hasPermission(uri: Uri): Boolean =
        contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }

    fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        // (empieza en la carpeta de ahora, si la hay)
        tree?.let { intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
        startActivityForResult(intent, PICK_FOLDER)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FOLDER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            // La carpeta anterior ya no hace falta
            tree?.let { old ->
                if (old != uri) try {
                    contentResolver.releasePersistableUriPermission(old,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                } catch (_: SecurityException) {}
            }
            tree = uri
            stack.clear()
            stack += DocumentsContract.getTreeDocumentId(uri)
            clearSearch()
            prefs.edit().putString("tree", uri.toString()).apply()
            reload()
        } else if (requestCode == EDIT) {
            // after the editor, the tags may have changed
            reload()
        }
    }

    private fun up() {
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1)
            clearSearch()
            reload()
        }
    }

    /** Goes up to the folder at LEVEL of the stack (0 is the chosen folder). */
    private fun upTo(level: Int) {
        if (level < 0 || level >= stack.size - 1) return
        while (stack.size > level + 1) stack.removeAt(stack.size - 1)
        clearSearch()
        reload()
    }

    /**
     * The path of the folder shown, from the top of the storage: the folders above the chosen one only say where
     * it is; the chosen one and those below it, but the last, can be touched to go back to them.
     */
    private fun pathLine(): CharSequence {
        val out = android.text.SpannableStringBuilder()
        // lo que hay encima de la carpeta elegida, sin enlace
        val above = Docs.path(stack[0]).split(" › ").dropLast(1)
        val names = above.map { it to -1 } + stack.mapIndexed { i, id -> Docs.folderName(id) to i }
        val accent = obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent)).let { a ->
            a.getColor(0, pathText.currentTextColor).also { a.recycle() }
        }
        for ((n, pair) in names.withIndex()) {
            val (name, level) = pair
            if (n > 0) out.append("  ›  ")
            val start = out.length
            out.append(name)
            // the folders one can go back to, in the colour of links, without underline
            if (level >= 0 && level < stack.size - 1) {
                out.setSpan(object : android.text.style.ClickableSpan() {
                    override fun onClick(widget: View) = upTo(level)
                    override fun updateDrawState(ds: android.text.TextPaint) {
                        ds.color = accent
                        ds.isUnderlineText = false
                    }
                }, start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return out
    }

    @Deprecated("Deprecated in Java")
    @Suppress("GestureBackNavigation")
    override fun onBackPressed() {
        if (stack.size > 1) up() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // Android 13 y posteriores: Atrás sube de carpeta mientras haya adónde; arriba del todo, lo de siempre
    private var backCallback: Any? = null

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = stack.size > 1
        if (want && backCallback == null) {
            val cb = OnBackInvokedCallback { up() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb
        } else if (!want && backCallback != null) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback as OnBackInvokedCallback)
            backCallback = null
        }
    }

    /** Lists the folder shown now again, and reads the tags of its files. */
    fun reload() {
        mode?.finish()
        val t = tree
        invalidateOptionsMenu()
        updateBack()
        if (t == null) {
            all = emptyList()
            entries = emptyList()
            adapter.notifyDataSetChanged()
            pathText.visibility = View.GONE
            showEmpty(getString(R.string.no_folder), true)
            return
        }
        prefs.edit().putString("stack", JSONArray(stack).toString()).apply()
        pathText.visibility = View.VISIBLE
        // La ruta entera, desde la raíz del almacenamiento, con enlaces a las carpetas de arriba
        pathText.text = pathLine()
        // la flecha de la barra, solo si hay adónde subir
        actionBar?.setDisplayHomeAsUpEnabled(stack.size > 1)
        actionBar?.title = Docs.folderName(stack.last())
        val id = stack.last()
        val gen = ++generation
        // the names of the folders down to this one, for the patterns that read them
        val dirs = stack.map { Docs.folderName(it) }.filter { it != "/" }
        Work.run({ Docs.list(this, t, id, dirs) }) { r ->
            if (gen != generation) return@run
            r.onFailure {
                all = emptyList()
                entries = emptyList()
                adapter.notifyDataSetChanged()
                showEmpty(getString(R.string.folder_unreadable), true)
            }
            r.onSuccess { found ->
                all = found
                list.clearChoices()
                show()
                readSummaries(gen, found)
            }
        }
    }

    /** The list again, from everything in the folder: filtered by the search, then sorted. */
    private fun show() {
        handler.removeCallbacks(reshow)
        entries = arrange(all)
        adapter.notifyDataSetChanged()
        when {
            all.isEmpty() -> showEmpty(getString(R.string.folder_empty), false)
            entries.isEmpty() && query.isEmpty() -> showEmpty(getString(R.string.no_match_filter), false)
            entries.isEmpty() -> showEmpty(getString(R.string.no_match, query), false)
            else -> hideEmpty()
        }
        // el filtro, bajo el título, para no olvidarlo
        actionBar?.subtitle = if (showing == SHOW_ALL) null else resources.getStringArray(R.array.shows)[showing]
    }

    // Mientras llegan las etiquetas, la lista se rehace de vez en cuando, no con cada archivo
    private val reshow = Runnable { if (mode == null) show() }

    // Sin tildes ni mayúsculas, para buscar «cancion» y hallar «Canción»
    private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()

    private fun arrange(found: List<Entry>): List<Entry> {
        val q = plain(query.trim())
        var shown = if (q.isEmpty()) found else found.filter { e ->
            plain(e.name).contains(q) || (!e.folder && plain(summaries[key(e)]?.text ?: "").contains(q))
        }
        // Los filtros rápidos: solo los archivos ya leídos a los que les falta algo; las carpetas quedan
        if (showing != SHOW_ALL) shown = shown.filter { e ->
            val s = summaries[key(e)]
            e.folder || s != null && (if (showing == SHOW_INCOMPLETE) s.incomplete else !s.cover)
        }
        val natural = Natural()
        val byName = Comparator<Entry> { a, b -> natural.compare(a.name, b.name) }
        // los que aún no tienen etiquetas leídas, o les falta el campo, van al final
        fun text(e: Entry, get: (Summary) -> String) = summaries[key(e)]?.let(get)?.takeIf { it.isNotEmpty() }
        fun byText(get: (Summary) -> String) = Comparator<Entry> { a, b ->
            val x = text(a, get)
            val y = text(b, get)
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                else -> natural.compare(x, y)
            }
        }
        val files: Comparator<Entry> = when (sort) {
            SORT_TITLE -> byText { it.title }
            SORT_ARTIST -> byText { it.artist }
            SORT_TRACK -> compareBy { summaries[key(it)]?.track ?: Int.MAX_VALUE }
            SORT_DATE -> compareByDescending { it.modified }
            else -> byName
        }
        // Las carpetas, siempre arriba y por nombre
        return shown.filter { it.folder }.sortedWith(byName) + shown.filter { !it.folder }.sortedWith(files.then(byName))
    }

    private fun clearSearch() {
        query = ""
        searchItem?.collapseActionView()
    }

    private fun showEmpty(text: String, button: Boolean) {
        list.visibility = View.GONE
        empty.visibility = View.VISIBLE
        emptyText.text = text
        findViewById<View>(R.id.choose).visibility = if (button) View.VISIBLE else View.GONE
    }

    private fun hideEmpty() {
        list.visibility = View.VISIBLE
        empty.visibility = View.GONE
    }

    private fun key(e: Entry) = e.uri.toString() + "@" + e.modified + "@" + e.size

    // Las etiquetas de cada archivo, de una en una, en otro hilo
    private fun readSummaries(gen: Int, found: List<Entry>) {
        for (e in found) {
            if (e.folder || summaries.containsKey(key(e))) continue
            reader.execute {
                if (gen != generation) return@execute
                val summary = try {
                    val f = Work.read(this, e.uri)
                    val artist = Diffs.text(Fields.get(f.format, f.tag, Field.ARTIST))
                    val title = Diffs.text(Fields.get(f.format, f.tag, Field.TITLE))
                    val track = Fields.get(f.format, f.tag, Field.TRACK).firstOrNull()?.toIntOrNull() ?: Int.MAX_VALUE
                    val parts = listOf(f.format.label) + listOf(artist, title).filter { it.isNotEmpty() }.let {
                        if (it.isEmpty()) listOf(getString(R.string.no_tags)) else listOf(it.joinToString(" — "))
                    }
                    Summary(parts.joinToString(" · "), title, artist, track, Helpers.incomplete(f.format, f.tag),
                        f.tag.pictures.isNotEmpty())
                } catch (ex: Exception) {
                    Summary("⚠ " + Work.describe(this, ex))
                }
                Work.post {
                    summaries[key(e)] = summary
                    if (gen != generation) return@post
                    adapter.notifyDataSetChanged()
                    // Ordenar o filtrar por etiquetas: la lista se rehace cuando llegan
                    if (sort != SORT_NAME && sort != SORT_DATE || query.isNotEmpty() || showing != SHOW_ALL) {
                        handler.removeCallbacks(reshow)
                        handler.postDelayed(reshow, 400)
                    }
                }
            }
        }
    }

    private fun open(e: Entry) {
        if (e.folder) {
            stack += e.id
            clearSearch()
            reload()
        } else {
            // the editor gets the other files of the list too, to go to the next or the previous one
            val shown = entries.filter { !it.folder }
            edit(listOf(e), shown, shown.indexOf(e))
        }
    }

    private fun edit(files: List<Entry>, siblings: List<Entry> = emptyList(), at: Int = -1) {
        val intent = Intent(this, EditorActivity::class.java)
        intent.putParcelableArrayListExtra(EditorActivity.EXTRA_URIS, ArrayList(files.map { it.uri }))
        if (siblings.size > 1 && at >= 0) {
            intent.putParcelableArrayListExtra(EditorActivity.EXTRA_SIBLINGS, ArrayList(siblings.map { it.uri }))
            intent.putExtra(EditorActivity.EXTRA_INDEX, at)
        }
        startActivityForResult(intent, EDIT)
    }

    // --- la lista

    private val adapter = object : BaseAdapter() {
        override fun getCount() = entries.size
        override fun getItem(position: Int) = entries[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false

        override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
            val v = convert ?: layoutInflater.inflate(R.layout.entry_row, parent, false)
            val e = entries[position]
            v.findViewById<TextView>(R.id.mark).text = if (e.folder) "📁" else "♪"
            v.findViewById<TextView>(android.R.id.text1).text = e.name
            val second = v.findViewById<TextView>(android.R.id.text2)
            second.text = if (e.folder) "" else summaries[key(e)]?.text ?: "…"
            second.visibility = if (e.folder) View.GONE else View.VISIBLE
            return v
        }
    }

    /** The files and folders chosen in the list, in its order. */
    private fun chosen(): List<Entry> {
        val checked = list.checkedItemPositions
        return entries.indices.filter { checked.get(it) }.map { entries[it] }
    }

    private val selection = object : AbsListView.MultiChoiceModeListener {
        override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean {
            mode = m
            menu.add(0, ACT_EDIT, 0, R.string.action_edit).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            menu.add(0, ACT_ALL, 1, R.string.action_all)
            menu.add(0, ACT_NUMBER, 2, R.string.action_number)
            menu.add(0, ACT_FROM_NAME, 3, R.string.action_from_name)
            menu.add(0, ACT_TO_NAME, 4, R.string.action_to_name)
            menu.add(0, ACT_FILL, 5, R.string.action_fill)
            menu.add(0, ACT_REPLACE, 6, R.string.action_replace)
            menu.add(0, ACT_TRACKS, 7, R.string.action_tracks)
            menu.add(0, ACT_COPY, 8, R.string.action_copy)
            // pegar, solo si hay algo copiado
            if (Actions.clip != null) menu.add(0, ACT_PASTE, 9, R.string.action_paste)
            menu.add(0, ACT_RENAME_FOLDERS, 10, R.string.action_rename_folders)
            menu.add(0, ACT_PLAYLIST, 11, R.string.action_playlist)
            return true
        }

        override fun onPrepareActionMode(m: ActionMode, menu: Menu) = false

        override fun onItemCheckedStateChanged(m: ActionMode, position: Int, id: Long, checked: Boolean) {
            // folders count as one each; what they hold is looked for when an action is chosen
            val n = chosen().size
            m.title = resources.getQuantityString(R.plurals.selected, n, n)
            if (n == 0) m.finish()
        }

        override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
            val picked = chosen()
            val t = tree ?: return false
            when (item.itemId) {
                ACT_ALL -> {
                    for (i in entries.indices) list.setItemChecked(i, true)
                    return true
                }
                // copiar: de un archivo, uno solo
                ACT_COPY -> {
                    if (picked.size == 1 && !picked[0].folder) { Actions.copy(this@MainActivity, picked[0]); m.finish() }
                    else toast(getString(R.string.copy_one))
                    return true
                }
                // the folders themselves, not what they hold
                ACT_RENAME_FOLDERS -> {
                    val folders = picked.filter { it.folder }
                    if (folders.isEmpty()) { toast(getString(R.string.select_folders)); return true }
                    Actions.renameFolders(this@MainActivity, t, folders, all.filter { it.folder })
                    m.finish()
                    return true
                }
            }
            val here = stack.last()
            val dirs = stack.map { Docs.folderName(it) }.filter { it != "/" }
            val action: (List<Entry>) -> Unit = when (item.itemId) {
                ACT_EDIT -> { files -> edit(files) }
                ACT_NUMBER -> { files -> Batch.number(this@MainActivity, files) }
                ACT_FROM_NAME -> { files -> Batch.fromName(this@MainActivity, files) }
                ACT_TO_NAME -> { files -> Batch.toName(this@MainActivity, files) }
                ACT_REPLACE -> { files -> Batch.replace(this@MainActivity, files) }
                ACT_FILL -> { files -> Actions.fill(this@MainActivity, files) }
                ACT_TRACKS -> { files -> Actions.trackList(this@MainActivity, files) }
                ACT_PASTE -> { files -> Actions.paste(this@MainActivity, files) }
                ACT_PLAYLIST -> { files -> Actions.playlist(this@MainActivity, t, here, dirs, files) }
                else -> return false
            }
            // Las carpetas se cambian por los archivos que tienen dentro
            Batch.gather(this@MainActivity, tree, picked, action)
            m.finish()
            return true
        }

        override fun onDestroyActionMode(m: ActionMode) {
            mode = null
            // what arrived during the selection may change the order now
            if (sort != SORT_NAME || query.isNotEmpty() || showing != SHOW_ALL) handler.post(reshow)
        }
    }

    // --- el menú

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Buscar: una caja en la barra, que filtra mientras se escribe
        val search = SearchView(this).apply {
            queryHint = getString(R.string.search_hint)
            setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(text: String?): Boolean { clearFocus(); return true }
                override fun onQueryTextChange(text: String?): Boolean {
                    // («query» a secas sería el de la caja)
                    if ((text ?: "") == this@MainActivity.query) return true
                    this@MainActivity.query = text ?: ""
                    mode?.finish()
                    list.clearChoices()
                    show()
                    return true
                }
            })
        }
        searchItem = menu.add(0, MENU_SEARCH, 0, R.string.search).setIcon(R.drawable.ic_search).setActionView(search)
            .setShowAsActionFlags(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
        searchItem?.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem) = true
            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                // al cerrar la caja, la lista entera otra vez
                if (query.isNotEmpty()) { query = ""; show() }
                return true
            }
        })
        menu.add(0, MENU_SORT, 1, R.string.sort).setIcon(R.drawable.ic_sort).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, MENU_SHOW, 2, R.string.show_files)
        menu.add(0, MENU_FOLDER, 2, R.string.choose_folder)
        menu.add(0, MENU_UNDO, 3, R.string.undo)
        menu.add(0, MENU_SETTINGS, 4, R.string.settings)
        menu.add(0, MENU_HELP, 5, R.string.help)
        menu.add(0, MENU_LICENCES, 6, R.string.licences)
        menu.add(0, MENU_ABOUT, 7, R.string.about)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(MENU_UNDO)?.isEnabled = !Work.history(this).isEmpty()
        // sin carpeta no hay nada que buscar ni ordenar
        menu.findItem(MENU_SEARCH)?.isVisible = tree != null
        menu.findItem(MENU_SORT)?.isVisible = tree != null
        menu.findItem(MENU_SHOW)?.isVisible = tree != null
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            // la flecha de la barra: una carpeta arriba
            android.R.id.home -> up()
            MENU_SORT -> AlertDialog.Builder(this).setTitle(R.string.sort_by)
                .setSingleChoiceItems(R.array.sorts, sort) { d, which ->
                    sort = which
                    prefs.edit().putInt("sort", sort).apply()
                    d.dismiss()
                    show()
                }
                .setNegativeButton(android.R.string.cancel, null).show()
            // Los filtros rápidos: todos, los que tienen etiquetas incompletas, los que no tienen portada
            MENU_SHOW -> AlertDialog.Builder(this).setTitle(R.string.show_files)
                .setSingleChoiceItems(R.array.shows, showing) { d, which ->
                    showing = which
                    d.dismiss()
                    show()
                }
                .setNegativeButton(android.R.string.cancel, null).show()
            MENU_FOLDER -> pickFolder()
            MENU_UNDO -> Batch.undo(this) { reload() }
            MENU_SETTINGS -> Dialogs.settings(this)
            MENU_HELP -> Dialogs.help(this)
            MENU_LICENCES -> Dialogs.licences(this)
            MENU_ABOUT -> Dialogs.about(this)
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    /** After a renaming, the list again (the URIs changed). */
    fun renamed() {
        summaries.clear()
        reload()
    }
}

/** Pads VIEW so that nothing lies under the system bars (edge to edge, as Android 15 wants). */
fun insets(view: View) {
    view.setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        insets
    }
}

/** A short message at the bottom of the screen. */
fun Activity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
