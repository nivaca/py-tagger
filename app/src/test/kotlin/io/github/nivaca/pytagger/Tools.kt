// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Ayudas de las pruebas: copiar un archivo de muestra a una carpeta
 * temporal, abrirlo para escribir, y preguntar a otros programas qué ven
 * en él: mutagen (las etiquetas) y ffmpeg (el sonido decodificado). Si no
 * están instalados, las pruebas que los usan se saltan.
 */
package io.github.nivaca.pytagger

import org.json.JSONObject
import org.junit.Assume
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

object Tools {
    val dir: File by lazy { Files.createTempDirectory("py-tagger-test").toFile().also { it.deleteOnExit() } }

    /** A fresh copy of the sample NAME (in src/test/resources). */
    fun sample(name: String): File {
        val input = Tools::class.java.classLoader!!.getResourceAsStream(name) ?: error("no sample $name")
        val out = File.createTempFile("sample-", "-$name", dir)
        input.use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }

    fun bytes(name: String): ByteArray = Tools::class.java.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }

    /** Runs ACTION with FILE open for reading and writing. */
    fun <T> open(file: File, action: (Target) -> T): T = RandomAccessFile(file, "rw").use { action(ChannelTarget(it.channel)) }

    fun read(file: File): TagFile = open(file) { Codecs.read(it) }

    /** Reads FILE, applies CHANGE to its tag and saves it. Returns the undo. */
    fun edit(file: File, options: Options = Options(), change: (TagFile, Tag) -> Tag): Undo = open(file) { t ->
        val f = Codecs.read(t)
        Saver.save(t, f, change(f, f.tag), options, dir)
    }

    private fun run(vararg command: String): String? = try {
        val p = ProcessBuilder(*command).redirectErrorStream(false).start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        if (p.waitFor() != 0) error("${command.first()} failed: $err") else out
    } catch (_: java.io.IOException) {
        null
    }

    // Lo que mutagen ve: las claves con sus valores (como texto), las imágenes y la duración
    private const val MUTAGEN = """
import json, sys
import mutagen
from mutagen.id3 import ID3
f = mutagen.File(sys.argv[1])
out = {"tags": {}, "pictures": 0, "length": f.info.length, "sample_rate": getattr(f.info, "sample_rate", 0)}
t = f.tags
if t is not None:
    if isinstance(t, ID3):
        out["version"] = "2.%d" % t.version[1]
        for k, fr in t.items():
            if k.startswith("APIC"):
                out["pictures"] += 1
            elif hasattr(fr, "text"):
                out["tags"][k] = [str(x) for x in fr.text]
            elif hasattr(fr, "url"):
                out["tags"][k] = [fr.url]
    elif hasattr(t, "keys") and f.__class__.__name__ == "MP4":
        for k, v in t.items():
            if k == "covr":
                out["pictures"] += len(v)
            else:
                out["tags"][k] = [("%d/%d" % x if isinstance(x, tuple) else (x.decode("utf-8") if isinstance(x, bytes) else str(x))) for x in v]
    else:
        for k, v in t.items():
            if k.lower() == "metadata_block_picture":
                out["pictures"] += len(v)
            else:
                out["tags"][k.upper()] = list(v)
if hasattr(f, "pictures"):
    out["pictures"] += len(f.pictures)
print(json.dumps(out))
"""

    /** What mutagen reads in FILE; the test is skipped if mutagen is not there. */
    fun mutagen(file: File): JSONObject {
        val ok = try { run("python3", "-c", "import mutagen") != null } catch (_: IllegalStateException) { false }
        Assume.assumeTrue("mutagen is not installed", ok)
        return JSONObject(run("python3", "-c", MUTAGEN, file.path)!!)
    }

    /** The values mutagen reads under KEY. */
    fun mutagenValues(file: File, key: String): List<String> {
        val tags = mutagen(file).getJSONObject("tags")
        if (!tags.has(key)) return emptyList()
        val a = tags.getJSONArray(key)
        return (0 until a.length()).map { a.getString(it) }
    }

    /** The MD5 of the sound of FILE as ffmpeg decodes it; the test is skipped without ffmpeg. */
    fun decoded(file: File): String {
        val out = run("ffmpeg", "-v", "error", "-i", file.path, "-map", "0:a", "-f", "md5", "-")
        Assume.assumeTrue("ffmpeg is not installed", out != null)
        return out!!.trim()
    }
}
