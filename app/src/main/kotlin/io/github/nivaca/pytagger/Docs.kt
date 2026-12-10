// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los archivos, a través del acceso a documentos de Android: la carpeta que
 * se eligió (un árbol, con permiso para escribir), sus subcarpetas y
 * archivos, abrir un documento para leer o escribir por posición, su
 * nombre, su fecha, cambiarle el nombre, y escribir un archivo de texto
 * nuevo (una lista de reproducción).
 *
 * La fecha de modificación: Android no da una forma de ponerla a un
 * documento. Si el documento está en el almacenamiento del teléfono, se
 * intenta con su ruta; Android solo lo permite si la app tiene «Acceso a
 * todos los archivos».
 */
package io.github.nivaca.pytagger

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import java.io.File
import java.io.FileDescriptor
import java.io.IOException

/** A file or folder of the tree: its URI, document id, name, whether it is a folder, size and date (ms); PARENT is
 * the id of the folder it is in, and DIRS the names of the folders above it, from the top down. */
data class Entry(val uri: Uri, val id: String, val name: String, val folder: Boolean, val size: Long, val modified: Long,
                 val parent: String = "", val dirs: List<String> = emptyList())

/** A Target over a document opened for reading and writing, by position (pread and pwrite). */
class FdTarget(private val pfd: ParcelFileDescriptor) : Target, AutoCloseable {
    private val fd: FileDescriptor = pfd.fileDescriptor

    override val size: Long get() = try { Os.fstat(fd).st_size } catch (e: ErrnoException) { throw IOException(e) }

    override fun read(pos: Long, len: Int): ByteArray {
        val n = maxOf(0L, minOf(len.toLong(), size - pos)).toInt()
        val out = ByteArray(n)
        var done = 0
        while (done < n) {
            val r = try { Os.pread(fd, out, done, n - done, pos + done) } catch (e: ErrnoException) { throw IOException(e) }
            if (r <= 0) break
            done += r
        }
        return if (done == n) out else out.copyOf(done)
    }

    override fun write(pos: Long, b: ByteArray) {
        var done = 0
        while (done < b.size) {
            val w = try { Os.pwrite(fd, b, done, b.size - done, pos + done) } catch (e: ErrnoException) { throw IOException(e) }
            if (w <= 0) throw IOException("nothing written")
            done += w
        }
    }

    override fun truncate(size: Long) = try { Os.ftruncate(fd, size) } catch (e: ErrnoException) { throw IOException(e) }

    override fun force() = try { Os.fsync(fd) } catch (e: ErrnoException) { throw IOException(e) }

    override fun close() = pfd.close()
}

/** A Source over a document opened only for reading. */
class FdSource(private val pfd: ParcelFileDescriptor) : Source, AutoCloseable {
    private val inner = FdTarget(pfd)
    override val size: Long get() = inner.size
    override fun read(pos: Long, len: Int): ByteArray = inner.read(pos, len)
    override fun close() = pfd.close()
}

object Docs {
    /** The children of folder ID in TREE: folders first, then audio files, each group by name. DIRS are the names
     * of the folders down to ID, ID's own included. */
    fun list(context: Context, tree: Uri, id: String, dirs: List<String> = emptyList()): List<Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val out = mutableListOf<Entry>()
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val docId = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                val folder = mime == Document.MIME_TYPE_DIR
                // (los archivos ocultos y lo que no es audio no se muestran)
                if (name.startsWith(".")) continue
                if (!folder && !Codecs.isAudioName(name) && !mime.startsWith("audio/")) continue
                out += Entry(DocumentsContract.buildDocumentUriUsingTree(tree, docId), docId, name, folder,
                    if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4), id, dirs)
            }
        }
        val natural = Natural()
        return out.sortedWith(compareBy<Entry> { !it.folder }.thenComparator { a, b -> natural.compare(a.name, b.name) })
    }

    /**
     * The audio files of ENTRIES, in their order, each folder replaced by every file under it, at any depth (its
     * own files first, then its folders). FOUND hears how many there are so far; STOP ends the search early.
     */
    fun files(context: Context, tree: Uri, entries: List<Entry>, found: (Int) -> Unit = {},
              stop: () -> Boolean = { false }): List<Entry> {
        val out = mutableListOf<Entry>()
        val seen = HashSet<String>()
        fun walk(e: Entry) {
            if (stop()) return
            if (!e.folder) {
                if (seen.add(e.id)) out += e
                return
            }
            // (una carpeta ilegible no detiene las demás)
            val children = try { list(context, tree, e.id, e.dirs + e.name) } catch (_: Exception) { return }
            children.filter { !it.folder }.forEach { walk(it) }
            found(out.size)
            children.filter { it.folder }.forEach { walk(it) }
        }
        entries.forEach { walk(it) }
        return out
    }

    /** The display name of URI ("" if unknown). */
    fun name(context: Context, uri: Uri): String = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: ""
    } catch (_: Exception) {
        uri.lastPathSegment?.substringAfterLast('/') ?: ""
    }

    /** The modification time of URI in ms, or 0. */
    fun modified(context: Context, uri: Uri): Long = try {
        context.contentResolver.query(uri, arrayOf(Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        } ?: 0L
    } catch (_: Exception) {
        0L
    }

    /** Opens URI for reading. */
    fun source(context: Context, uri: Uri): FdSource =
        FdSource(context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("cannot open $uri"))

    /** Opens URI for reading and writing; a SecurityException if the app may only read it. */
    fun target(context: Context, uri: Uri): FdTarget =
        FdTarget(context.contentResolver.openFileDescriptor(uri, "rw") ?: throw IOException("cannot open $uri"))

    /** The file on the phone's storage behind URI, when Android tells where it is (a document of the
     * external storage provider), or null. */
    fun file(uri: Uri): File? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = try { DocumentsContract.getDocumentId(uri) } catch (_: IllegalArgumentException) { return null }
        val volume = id.substringBefore(':')
        val path = id.substringAfter(':', "")
        // «primary» es la memoria interna; las tarjetas tienen su número de serie
        val root = if (volume.equals("primary", true)) Environment.getExternalStorageDirectory().path else "/storage/$volume"
        return File(root, path)
    }

    /** Sets the modification time of URI to MS. False if Android does not allow it. */
    fun setModified(uri: Uri, ms: Long): Boolean {
        if (ms <= 0) return false
        val f = file(uri) ?: return false
        return try { f.exists() && f.setLastModified(ms) } catch (_: SecurityException) { false }
    }

    /** Whether the app may change file dates: it has "All files access". */
    fun mayKeepDates(): Boolean =
        // Android 10 no tiene ese permiso
        android.os.Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    /** Renames URI to NAME; the new URI, or null if the folder does not allow it. */
    fun rename(context: Context, uri: Uri, name: String): Uri? = try {
        DocumentsContract.renameDocument(context.contentResolver, uri, name)
    } catch (_: Exception) {
        null
    }

    /** The URI of the file NAME in folder ID of TREE, whatever its kind, or null if there is none. */
    fun child(context: Context, tree: Uri, id: String, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                // (los nombres se comparan como el sistema de archivos: sin mayúsculas)
                if (c.getString(1).equals(name, ignoreCase = true)) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        }
        return null
    }

    /** Writes TEXT, in UTF-8, as the file NAME of type MIME in folder ID of TREE, over the one there if any. */
    fun writeText(context: Context, tree: Uri, id: String, name: String, mime: String, text: String) {
        val uri = child(context, tree, id, name)
            ?: DocumentsContract.createDocument(context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, id), mime, name)
            ?: throw IOException("cannot create $name")
        // «wt»: lo de antes se borra
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot write $name")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** Where folder ID is, for the line under the title: "Music › Albums › One". */
    fun path(id: String): String {
        val volume = id.substringBefore(':')
        val path = id.substringAfter(':', "")
        val root = if (volume == "primary") "/" else volume
        return if (path.isEmpty()) root else path.split('/').filter { it.isNotEmpty() }.joinToString(" › ")
    }

    /** The name of the folder ID of a tree, for the title. */
    fun folderName(id: String): String {
        val path = id.substringAfter(':', id)
        return if (path.isEmpty()) id.substringBefore(':').let { if (it == "primary") "/" else it } else path.substringAfterLast('/')
    }
}

/**
 * Texts in the order people expect: the numbers in them by their value («Track 2» before «Track 10»), the rest as
 * the language of the phone sorts it (COLLATOR).
 */
class Natural(private val collator: java.text.Collator = java.text.Collator.getInstance()) : Comparator<String> {
    // trozos de cifras y trozos de lo demás
    private val chunk = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = chunk.findAll(a).map { it.value }.toList()
        val y = chunk.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]
            val q = y[i]
            val c = if (p[0].isDigit() && q[0].isDigit()) {
                // by value first; "07" and "7" then by their length
                val n = p.trimStart('0').ifEmpty { "0" }
                val m = q.trimStart('0').ifEmpty { "0" }
                if (n.length != m.length) n.length - m.length else n.compareTo(m).takeIf { it != 0 } ?: (p.length - q.length)
            // («No. 6» y «No.6» van juntos: los espacios junto a un número no cuentan)
            } else collator.compare(p.trim(), q.trim())
            if (c != 0) return c
        }
        return x.size - y.size
    }
}
