// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que leen y escriben los formatos: el archivo como bytes a los que se
 * llega por posición (Source), sin cargarlo entero, y las cuentas de
 * siempre: enteros de 16, 24, 32 y 64 bits en los dos órdenes, los
 * enteros «syncsafe» de ID3 y un búfer que crece para armar lo nuevo.
 */
package io.github.nivaca.pytagger

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** A file read by position. */
interface Source {
    val size: Long

    /** LEN bytes from POS; fewer only at the end of the file. */
    fun read(pos: Long, len: Int): ByteArray
}

/** A Source over bytes in memory (the tests, and small files). */
class MemorySource(private val bytes: ByteArray) : Source {
    override val size: Long get() = bytes.size.toLong()
    override fun read(pos: Long, len: Int): ByteArray {
        if (pos >= bytes.size) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), pos + len).toInt()
        return bytes.copyOfRange(pos.toInt(), end)
    }
}

/** A Source over a file on disk, read only. */
class FileSource(file: File) : Source, AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    override val size: Long get() = raf.length()
    override fun read(pos: Long, len: Int): ByteArray {
        val n = maxOf(0L, minOf(len.toLong(), size - pos)).toInt()
        val out = ByteArray(n)
        raf.seek(pos)
        raf.readFully(out)
        return out
    }
    override fun close() = raf.close()
}

object Bytes {
    /** Reads exactly LEN bytes at POS, or the file is cut. */
    fun exact(src: Source, pos: Long, len: Int): ByteArray {
        val b = src.read(pos, len)
        if (b.size < len) damaged("the file ends at ${src.size}, before byte ${pos + len}")
        return b
    }

    // Los enteros grandes primero (big-endian), como en ID3, FLAC y MP4
    fun be16(b: ByteArray, i: Int): Int = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
    fun be24(b: ByteArray, i: Int): Int = (be16(b, i) shl 8) or (b[i + 2].toInt() and 0xFF)
    fun be32(b: ByteArray, i: Int): Long = ((be16(b, i).toLong()) shl 16) or be16(b, i + 2).toLong()
    fun be64(b: ByteArray, i: Int): Long = (be32(b, i) shl 32) or be32(b, i + 4)

    // little-endian, as Vorbis comments and Ogg pages store them
    fun le16(b: ByteArray, i: Int): Int = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    fun le32(b: ByteArray, i: Int): Long = le16(b, i).toLong() or (le16(b, i + 2).toLong() shl 16)
    fun le64(b: ByteArray, i: Int): Long = le32(b, i) or (le32(b, i + 4) shl 32)

    /** A 28-bit "syncsafe" integer of ID3 (seven bits per byte). */
    fun syncsafe(b: ByteArray, i: Int): Int =
        ((b[i].toInt() and 0x7F) shl 21) or ((b[i + 1].toInt() and 0x7F) shl 14) or
            ((b[i + 2].toInt() and 0x7F) shl 7) or (b[i + 3].toInt() and 0x7F)

    fun syncsafeBytes(n: Int): ByteArray {
        if (n < 0 || n >= (1 shl 28)) throw TagException(TagException.Kind.TOO_BIG, "$n bytes do not fit in ID3v2")
        return byteArrayOf((n shr 21 and 0x7F).toByte(), (n shr 14 and 0x7F).toByte(),
            (n shr 7 and 0x7F).toByte(), (n and 0x7F).toByte())
    }

    fun be32Bytes(n: Long): ByteArray =
        byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())

    fun be64Bytes(n: Long): ByteArray = be32Bytes(n ushr 32) + be32Bytes(n and 0xFFFFFFFFL)

    fun le32Bytes(n: Long): ByteArray =
        byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())

    /** The ASCII (Latin-1) text of LEN bytes at I. */
    fun latin1(b: ByteArray, i: Int, len: Int): String = String(b, i, len, Charsets.ISO_8859_1)

    /** SHA-256 of the bytes from START to END of SRC, read a piece at a time. */
    fun digest(src: Source, start: Long, end: Long): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        var pos = start
        while (pos < end) {
            val piece = src.read(pos, minOf(CHUNK.toLong(), end - pos).toInt())
            if (piece.isEmpty()) break
            md.update(piece)
            pos += piece.size
        }
        return md.digest()
    }

    // lo que se lee o se copia de una vez
    const val CHUNK = 1 shl 20
}

/** A growing buffer for new tags. */
class Out {
    private val buf = ByteArrayOutputStream()
    val size: Int get() = buf.size()

    fun bytes(b: ByteArray): Out { buf.write(b); return this }
    fun byte(v: Int): Out { buf.write(v); return this }
    fun latin1(s: String): Out = bytes(s.toByteArray(Charsets.ISO_8859_1))
    fun be16(v: Int): Out = byte(v shr 8 and 0xFF).byte(v and 0xFF)
    fun be24(v: Int): Out = byte(v shr 16 and 0xFF).be16(v and 0xFFFF)
    fun be32(v: Long): Out = bytes(Bytes.be32Bytes(v))
    fun be64(v: Long): Out = bytes(Bytes.be64Bytes(v))
    fun le32(v: Long): Out = bytes(Bytes.le32Bytes(v))
    fun zeros(n: Int): Out { buf.write(ByteArray(n)); return this }
    fun reset() = buf.reset()
    fun toByteArray(): ByteArray = buf.toByteArray()
}
