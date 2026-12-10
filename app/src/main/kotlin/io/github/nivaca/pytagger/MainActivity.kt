// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La ventana principal: la carpeta elegida, con sus subcarpetas y sus
 * archivos de audio. Un toque en una carpeta entra en ella (Atrás, o un
 * toque en la ruta, sube); un toque en un archivo lo abre en el editor.
 * Mantener pulsado un archivo empieza la selección, para editar varios
 * juntos, numerarlos o pasar del nombre a las etiquetas y al revés.
 *
 * Bajo cada nombre va lo que dicen sus etiquetas (artista y título), que
 * se leen poco a poco, sin detener la ventana.
 */
package io.github.nivaca.pytagger

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
        // las acciones de la selección
        private const val ACT_EDIT = 11
        private const val ACT_NUMBER = 12
        private const val ACT_FROM_NAME = 13
        private const val ACT_TO_NAME = 14
        private const val ACT_ALL = 15
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var list: ListView
    private lateinit var pathText: TextView
    private lateinit var empty: View
    private lateinit var emptyText: TextView

    // the chosen tree, and the folders from its root down to the one shown
    private var tree: Uri? = null
    private val stack = mutableListOf<String>()
    private var entries = listOf<Entry>()
    // lo que dicen las etiquetas de cada archivo, por URI y fecha, según se van leyendo
    private val summaries = HashMap<String, String>()
    private val reader = Executors.newSingleThreadExecutor()
    // each listing has its number, so that the summaries of an old one are dropped
    private var generation = 0
    private var mode: ActionMode? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        setContentView(R.layout.main)
        setActionBar(findViewById(R.id.toolbar))
        // De borde a borde (obligatorio desde Android 15): nada queda bajo las barras del sistema
        insets(findViewById(R.id.root))
        list = findViewById(R.id.list)
        pathText = findViewById(R.id.path)
        empty = findViewById(R.id.empty)
        emptyText = findViewById(R.id.empty_text)
        findViewById<View>(R.id.choose).setOnClickListener { pickFolder() }
        pathText.setOnClickListener { up() }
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
            reload()
        }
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
            entries = emptyList()
            adapter.notifyDataSetChanged()
            pathText.visibility = View.GONE
            showEmpty(getString(R.string.no_folder), true)
            return
        }
        prefs.edit().putString("stack", JSONArray(stack).toString()).apply()
        pathText.visibility = View.VISIBLE
        // La ruta entera, desde la raíz del almacenamiento; «↑» si se puede subir
        pathText.text = (if (stack.size > 1) "↑  " else "") + Docs.path(stack.last())
        actionBar?.title = Docs.folderName(stack.last())
        val id = stack.last()
        val gen = ++generation
        Work.run({ Docs.list(this, t, id) }) { r ->
            if (gen != generation) return@run
            r.onFailure {
                entries = emptyList()
                adapter.notifyDataSetChanged()
                showEmpty(getString(R.string.folder_unreadable), true)
            }
            r.onSuccess { found ->
                entries = found
                list.clearChoices()
                adapter.notifyDataSetChanged()
                if (found.isEmpty()) showEmpty(getString(R.string.folder_empty), false) else hideEmpty()
                readSummaries(gen, found)
            }
        }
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
                val text = try {
                    val f = Work.read(this, e.uri)
                    val artist = Diffs.text(Fields.get(f.format, f.tag, Field.ARTIST))
                    val title = Diffs.text(Fields.get(f.format, f.tag, Field.TITLE))
                    val parts = listOf(f.format.label) + listOf(artist, title).filter { it.isNotEmpty() }.let {
                        if (it.isEmpty()) listOf(getString(R.string.no_tags)) else listOf(it.joinToString(" — "))
                    }
                    parts.joinToString(" · ")
                } catch (ex: Exception) {
                    "⚠ " + Work.describe(this, ex)
                }
                Work.post {
                    summaries[key(e)] = text
                    if (gen == generation) adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun open(e: Entry) {
        if (e.folder) {
            stack += e.id
            reload()
        } else edit(listOf(e))
    }

    private fun edit(files: List<Entry>) {
        val intent = Intent(this, EditorActivity::class.java)
        intent.putParcelableArrayListExtra(EditorActivity.EXTRA_URIS, ArrayList(files.map { it.uri }))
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
            second.text = if (e.folder) "" else summaries[key(e)] ?: "…"
            second.visibility = if (e.folder) View.GONE else View.VISIBLE
            return v
        }
    }

    /** The files chosen in the list, in its order. */
    private fun chosen(): List<Entry> {
        val checked = list.checkedItemPositions
        return entries.indices.filter { checked.get(it) && !entries[it].folder }.map { entries[it] }
    }

    private val selection = object : AbsListView.MultiChoiceModeListener {
        override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean {
            mode = m
            menu.add(0, ACT_EDIT, 0, R.string.action_edit).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            menu.add(0, ACT_NUMBER, 1, R.string.action_number)
            menu.add(0, ACT_FROM_NAME, 2, R.string.action_from_name)
            menu.add(0, ACT_TO_NAME, 3, R.string.action_to_name)
            menu.add(0, ACT_ALL, 4, R.string.action_all)
            return true
        }

        override fun onPrepareActionMode(m: ActionMode, menu: Menu) = false

        override fun onItemCheckedStateChanged(m: ActionMode, position: Int, id: Long, checked: Boolean) {
            // Las carpetas no se seleccionan
            if (checked && entries[position].folder) {
                list.setItemChecked(position, false)
                return
            }
            val n = chosen().size
            m.title = resources.getQuantityString(R.plurals.selected, n, n)
            if (n == 0) m.finish()
        }

        override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
            val files = chosen()
            when (item.itemId) {
                ACT_ALL -> {
                    for (i in entries.indices) if (!entries[i].folder) list.setItemChecked(i, true)
                    return true
                }
                ACT_EDIT -> edit(files)
                ACT_NUMBER -> Batch.number(this@MainActivity, files)
                ACT_FROM_NAME -> Batch.fromName(this@MainActivity, files)
                ACT_TO_NAME -> Batch.toName(this@MainActivity, files)
                else -> return false
            }
            m.finish()
            return true
        }

        override fun onDestroyActionMode(m: ActionMode) {
            mode = null
        }
    }

    // --- el menú

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_FOLDER, 0, R.string.choose_folder)
        menu.add(0, MENU_UNDO, 1, R.string.undo)
        menu.add(0, MENU_SETTINGS, 2, R.string.settings)
        menu.add(0, MENU_HELP, 3, R.string.help)
        menu.add(0, MENU_LICENCES, 4, R.string.licences)
        menu.add(0, MENU_ABOUT, 5, R.string.about)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(MENU_UNDO)?.isEnabled = !Work.history(this).isEmpty()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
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
