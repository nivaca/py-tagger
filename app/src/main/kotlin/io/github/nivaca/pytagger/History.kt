// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que deshace el último guardado: de cada archivo, su cabeza y su cola
 * de antes (las etiquetas viejas, byte a byte), el resumen del audio para
 * comprobar que sigue siendo el mismo archivo, y su fecha; y de cada
 * archivo renombrado, su nombre de antes.
 *
 * Se guarda en una carpeta de la app (files/undo): un índice en JSON y un
 * par de archivos por cada uno. Guardar otra vez lo reemplaza; solo se
 * deshace lo último.
 */
package io.github.nivaca.pytagger

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A saved file, to put back: URI and NAME, its old head and tail, the Ogg numbering, the digest of its audio
 * and its date before (ms, 0 if unknown). */
class Saved(val uri: String, val name: String, val undo: Undo, val digest: ByteArray, val modified: Long)

/** A renamed file: its URI now, and its name before and after. */
data class Renamed(val uri: String, val old: String, val new: String)

class History(private val dir: File) {
    private val index = File(dir, "index.json")

    /** Forgets the last save. */
    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Keeps SAVED and RENAMED as the last save (what was there before is forgotten). */
    fun record(saved: List<Saved>, renamed: List<Renamed>) {
        clear()
        dir.mkdirs()
        val files = JSONArray()
        for ((i, s) in saved.withIndex()) {
            File(dir, "$i.head").writeBytes(s.undo.head)
            File(dir, "$i.tail").writeBytes(s.undo.tail)
            files.put(JSONObject().apply {
                put("uri", s.uri)
                put("name", s.name)
                put("digest", s.digest.joinToString("") { "%02x".format(it) })
                put("modified", s.modified)
                s.undo.renumber?.let { put("serial", it.serial); put("first", it.first) }
            })
        }
        val names = JSONArray()
        for (r in renamed) names.put(JSONObject().put("uri", r.uri).put("old", r.old).put("new", r.new))
        index.writeText(JSONObject().put("time", System.currentTimeMillis()).put("files", files).put("renamed", names).toString())
    }

    /** Whether there is nothing to undo. */
    fun isEmpty(): Boolean = !index.isFile

    /** The files and renamings of the last save, or empty lists. */
    fun load(): Pair<List<Saved>, List<Renamed>> {
        if (!index.isFile) return emptyList<Saved>() to emptyList()
        return try {
            val o = JSONObject(index.readText())
            val files = o.getJSONArray("files")
            val saved = (0 until files.length()).map { i ->
                val f = files.getJSONObject(i)
                val renumber = if (f.has("serial")) Renumber(f.getInt("serial"), f.getInt("first")) else null
                Saved(f.getString("uri"), f.getString("name"),
                    Undo(File(dir, "$i.head").readBytes(), File(dir, "$i.tail").readBytes(), renumber),
                    f.getString("digest").chunked(2).map { it.toInt(16).toByte() }.toByteArray(),
                    f.optLong("modified", 0))
            }
            val names = o.getJSONArray("renamed")
            val renamed = (0 until names.length()).map { i ->
                val r = names.getJSONObject(i)
                Renamed(r.getString("uri"), r.getString("old"), r.getString("new"))
            }
            saved to renamed
        } catch (_: Exception) {
            // un índice roto no deshace nada
            emptyList<Saved>() to emptyList()
        }
    }

    /** How many files the last save touched. */
    fun count(): Int = load().let { (s, r) -> (s.map { it.uri } + r.map { it.uri }).distinct().size }
}
