// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Cómo se escriben las etiquetas nuevas sin tocar el audio.
 *
 * Si la cabeza nueva mide lo mismo que la vieja (gracias al relleno), se
 * escribe encima, y la cola tras el audio: solo cambian los bytes de las
 * etiquetas. Si no, el archivo nuevo se arma entero en una copia aparte
 * (cabeza, audio copiado, cola) y luego se vuelca sobre el original.
 *
 * Después se lee otra vez y se comprueba que el audio sea el mismo, byte a
 * byte (en Ogg, los datos de cada página, cuyo número sí puede cambiar).
 * Si no lo es, se vuelve a poner lo que había. Lo que había (cabeza y cola
 * viejas) es también lo que guarda «Deshacer».
 */
package io.github.nivaca.pytagger

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** A file that can be read and written by position: on Android, a document opened "rw". */
interface Target : Source {
    fun write(pos: Long, b: ByteArray)
    fun truncate(size: Long)
    /** Waits until what was written is on the disk. */
    fun force()
}

/** A Target over a file channel (the tests, and the copy made while saving). */
class ChannelTarget(private val channel: FileChannel) : Target {
    override val size: Long get() = channel.size()

    override fun read(pos: Long, len: Int): ByteArray {
        val buf = ByteBuffer.allocate(maxOf(0L, minOf(len.toLong(), size - pos)).toInt())
        while (buf.hasRemaining()) {
            if (channel.read(buf, pos + buf.position()) < 0) break
        }
        return buf.array().copyOf(buf.position())
    }

    override fun write(pos: Long, b: ByteArray) {
        val buf = ByteBuffer.wrap(b)
        while (buf.hasRemaining()) channel.write(buf, pos + buf.position())
    }

    override fun truncate(size: Long) {
        channel.truncate(size)
    }

    override fun force() = channel.force(true)
}

/** What a file had before a save, to put it back: its head and tail, and for Ogg the numbering. */
class Undo(val head: ByteArray, val tail: ByteArray, val renumber: Renumber?)

object Saver {
    /** The head and tail of FILE as they are in SRC now, to undo a save. */
    fun snapshot(src: Source, file: TagFile, serial: Renumber?): Undo {
        if (file.audioStart > Int.MAX_VALUE || src.size - file.audioEnd > Int.MAX_VALUE) {
            throw TagException(TagException.Kind.TOO_BIG, "tags of more than 2 GB")
        }
        val head = Bytes.exact(src, 0, file.audioStart.toInt())
        val tail = Bytes.exact(src, file.audioEnd, (src.size - file.audioEnd).toInt())
        // (en Ogg, la numeración de ahora, para volver a ella)
        return Undo(head, tail, serial?.let { Renumber(it.serial, file.audioSequence) })
    }

    /** Whether REBUILD can be written over FILE without moving its audio. */
    fun inPlace(file: TagFile, rebuild: Rebuild): Boolean =
        rebuild.head.size.toLong() == file.audioStart &&
            (rebuild.renumber == null || rebuild.renumber.first == file.audioSequence)

    /**
     * Writes REBUILD into TARGET, whose tags were read as FILE: in place if it can, else through a copy in
     * TEMPDIR. Returns whether it was in place.
     */
    fun write(target: Target, file: TagFile, rebuild: Rebuild, tempDir: File): Boolean {
        if (inPlace(file, rebuild)) {
            target.write(0, rebuild.head)
            target.write(file.audioEnd, rebuild.tail)
            target.truncate(file.audioEnd + rebuild.tail.size)
            target.force()
            return true
        }
        val temp = File.createTempFile("py-tagger-", ".part", tempDir)
        try {
            RandomAccessFile(temp, "rw").use { raf ->
                val out = ChannelTarget(raf.channel)
                var pos = 0L
                out.write(pos, rebuild.head)
                pos += rebuild.head.size
                pos = copyAudio(target, file, rebuild.renumber, out, pos)
                out.write(pos, rebuild.tail)
                pos += rebuild.tail.size
                out.truncate(pos)
                out.force()
                // Ya completo, se vuelca sobre el original
                var at = 0L
                while (at < pos) {
                    val piece = out.read(at, minOf(Bytes.CHUNK.toLong(), pos - at).toInt())
                    target.write(at, piece)
                    at += piece.size
                }
                target.truncate(pos)
                target.force()
            }
        } finally {
            temp.delete()
        }
        return false
    }

    /** Copies the audio of FILE from SRC into OUT at POS; Ogg pages are numbered again if RENUMBER says so.
     * Returns the position after it. */
    private fun copyAudio(src: Source, file: TagFile, renumber: Renumber?, out: Target, start: Long): Long {
        var pos = start
        if (renumber == null || renumber.first == file.audioSequence) {
            var at = file.audioStart
            while (at < file.audioEnd) {
                val piece = src.read(at, minOf(Bytes.CHUNK.toLong(), file.audioEnd - at).toInt())
                if (piece.isEmpty()) damaged("the file got shorter while it was copied")
                out.write(pos, piece)
                pos += piece.size
                at += piece.size
            }
            return pos
        }
        // Página a página: las del flujo, con su número nuevo y su CRC
        var at = file.audioStart
        var seq = renumber.first
        while (at < file.audioEnd) {
            val page = OggPage.read(src, at)
            if (page == null) {
                // lo que no es una página se copia tal cual hasta el final
                val rest = src.read(at, (file.audioEnd - at).toInt())
                out.write(pos, rest)
                return pos + rest.size
            }
            val bytes = Bytes.exact(src, page.pos, (page.end - page.pos).toInt())
            if (page.serial == renumber.serial) {
                Bytes.le32Bytes(seq.toLong() and 0xFFFFFFFFL).copyInto(bytes, 18)
                seq++
                ByteArray(4).copyInto(bytes, 22)
                Bytes.le32Bytes(OggPage.crc(bytes).toLong() and 0xFFFFFFFFL).copyInto(bytes, 22)
            }
            out.write(pos, bytes)
            pos += bytes.size
            at = page.end
        }
        return pos
    }

    /**
     * Writes TAG into TARGET, read as FILE, and checks the result: the file must read again and its audio be the
     * same. If it is not, what was there is put back, and the error is thrown. Returns what undoes the save.
     */
    fun save(target: Target, file: TagFile, tag: Tag, options: Options, tempDir: File): Undo {
        val rebuild = file.build(target, tag, options)
        val undo = snapshot(target, file, rebuild.renumber)
        val digest = file.audioDigest(target)
        write(target, file, rebuild, tempDir)
        val problem = check(target, digest)
        if (problem != null) {
            // Se vuelve a lo de antes, y se dice
            restore(target, undo, tempDir)
            throw TagException(TagException.Kind.DAMAGED, "after writing, $problem; the file was put back")
        }
        return undo
    }

    /** Null if TARGET reads and its audio has DIGEST, else what is wrong. */
    fun check(target: Target, digest: ByteArray): String? {
        val again = try { Codecs.read(target) } catch (e: TagException) { return "the file does not read: ${e.message}" }
        if (!again.audioDigest(target).contentEquals(digest)) return "the audio is not the same"
        return null
    }

    /** Puts back the head and tail of UNDO into TARGET, around the same audio. */
    fun restore(target: Target, undo: Undo, tempDir: File) {
        val now = Codecs.read(target)
        val digest = now.audioDigest(target)
        write(target, now, Rebuild(undo.head, undo.tail, undo.renumber), tempDir)
        check(target, digest)?.let { throw TagException(TagException.Kind.DAMAGED, "undo: $it") }
    }
}
