// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * El trabajo que no se hace en el hilo de la ventana: leer las etiquetas,
 * guardarlas, cambiar nombres y deshacer. Todo va por un solo hilo, en
 * orden, y el resultado vuelve a la ventana.
 *
 * Antes de guardar, cada archivo se lee otra vez: si cambió desde que se
 * abrió (otra app lo tocó), no se escribe. Lo que había queda en History,
 * para «Deshacer».
 */
package io.github.nivaca.pytagger

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors

/** A file to save: its URI and name, the tags as read (BEFORE) and the new ones. */
class Job(val uri: Uri, val name: String, val before: TagFile, val tag: Tag)

/** What came of saving, renaming or undoing: how many files went well, the errors (name and reason), and how
 * many kept a new date because Android did not let it be put back. */
class Outcome(val done: Int, val errors: List<Pair<String, String>>, val datesLost: Int)

object Work {
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Runs TASK in the background and gives its result, or its error, to DONE in the window's thread. */
    fun <T> run(task: () -> T, done: (Result<T>) -> Unit) {
        executor.execute {
            val r = runCatching(task)
            main.post { done(r) }
        }
    }

    fun post(action: () -> Unit) { main.post(action) }

    fun history(context: Context) = History(File(context.filesDir, "undo"))

    /** The tags of URI. */
    fun read(context: Context, uri: Uri): TagFile = Docs.source(context, uri).use { Codecs.read(it) }

    /** Why E happened, for the screen. */
    fun describe(context: Context, e: Throwable): String = when (e) {
        is TagException -> context.getString(when (e.kind) {
            TagException.Kind.UNKNOWN -> R.string.error_unknown
            TagException.Kind.DAMAGED -> R.string.error_damaged
            TagException.Kind.UNSUPPORTED -> R.string.error_unsupported
            TagException.Kind.TOO_BIG -> R.string.error_too_big
        }) + " (" + e.message + ")"
        is Changed -> context.getString(R.string.error_changed)
        is SecurityException -> context.getString(R.string.error_read_only)
        is FileNotFoundException -> context.getString(R.string.error_not_found)
        is IOException -> context.getString(R.string.error_io, e.message ?: e.javaClass.simpleName)
        is OutOfMemoryError -> context.getString(R.string.error_memory)
        else -> e.toString()
    }

    /** The file changed after it was read. */
    class Changed : Exception()

    /** Saves JOBS one after the other, telling PROGRESS how many are done. The last save can then be undone. */
    fun save(context: Context, jobs: List<Job>, settings: Settings, progress: (Int) -> Unit): Outcome {
        val saved = mutableListOf<Saved>()
        val errors = mutableListOf<Pair<String, String>>()
        var datesLost = 0
        for ((i, job) in jobs.withIndex()) {
            try {
                val modified = Docs.modified(context, job.uri)
                var wrote = false
                Docs.target(context, job.uri).use { t ->
                    val now = Codecs.read(t)
                    // Si otro lo cambió desde que se leyó, no se pisa
                    if (now.tag != job.before.tag || now.audioStart != job.before.audioStart ||
                        now.audioEnd != job.before.audioEnd) throw Changed()
                    // (sin cambios y en la versión que toca, no se escribe nada)
                    if (now.tag == job.tag && !needsVersion(now, settings)) return@use
                    val digest = now.audioDigest(t)
                    val undo = Saver.save(t, now, job.tag, settings.options, context.cacheDir)
                    saved += Saved(job.uri.toString(), job.name, undo, digest, modified)
                    wrote = true
                }
                if (wrote && settings.keepDates && modified > 0 && !Docs.setModified(job.uri, modified)) datesLost++
            } catch (e: Exception) {
                errors += job.name to describe(context, e)
            } catch (e: OutOfMemoryError) {
                errors += job.name to describe(context, e)
            }
            Work.post { progress(i + 1) }
        }
        if (saved.isNotEmpty()) history(context).record(saved, emptyList())
        return Outcome(saved.size, errors, datesLost)
    }

    // Un MP3 con otra versión de ID3v2 que la de los ajustes se escribe aunque no cambie nada más
    private fun needsVersion(file: TagFile, settings: Settings): Boolean =
        file.format == Format.MP3 && file.version.startsWith("ID3v2.") && !file.version.startsWith("ID3v2.${settings.id3Version}")

    /** Renames each URI to its new name; the renamings can be undone. Returns the outcome and the new URIs. */
    fun rename(context: Context, names: List<Triple<Uri, String, String>>, progress: (Int) -> Unit): Pair<Outcome, Map<Uri, Uri>> {
        val done = mutableListOf<Renamed>()
        val errors = mutableListOf<Pair<String, String>>()
        val moved = mutableMapOf<Uri, Uri>()
        for ((i, n) in names.withIndex()) {
            val (uri, old, new) = n
            if (old == new) continue
            val to = Docs.rename(context, uri, new)
            if (to == null) errors += old to context.getString(R.string.error_rename)
            else {
                // (Android puede añadir « (1)» si el nombre ya existe)
                val real = Docs.name(context, to)
                done += Renamed(to.toString(), old, real)
                moved[uri] = to
            }
            Work.post { progress(i + 1) }
        }
        if (done.isNotEmpty()) history(context).record(emptyList(), done)
        return Outcome(done.size, errors, 0) to moved
    }

    /** Undoes the last save or renaming. */
    fun undo(context: Context, settings: Settings): Outcome {
        val history = history(context)
        val (saved, renamed) = history.load()
        val errors = mutableListOf<Pair<String, String>>()
        var done = 0
        var datesLost = 0
        for (s in saved) {
            try {
                val uri = Uri.parse(s.uri)
                Docs.target(context, uri).use { t ->
                    val now = Codecs.read(t)
                    // Solo si el audio es el que se guardó: si no, es otro archivo
                    if (!now.audioDigest(t).contentEquals(s.digest)) throw Changed()
                    Saver.restore(t, s.undo, context.cacheDir)
                }
                done++
                if (settings.keepDates && s.modified > 0 && !Docs.setModified(uri, s.modified)) datesLost++
            } catch (e: Exception) {
                errors += s.name to describe(context, e)
            }
        }
        for (r in renamed) {
            if (Docs.rename(context, Uri.parse(r.uri), r.old) != null) done++
            else errors += r.new to context.getString(R.string.error_rename)
        }
        history.clear()
        return Outcome(done, errors, datesLost)
    }
}
