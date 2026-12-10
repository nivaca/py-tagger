// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Qué formato es un archivo, por sus primeros bytes (no por su extensión,
 * que puede mentir), y el lector que le toca.
 */
package io.github.nivaca.pytagger

object Codecs {
    /** The tags of the file in SRC, read by the codec its first bytes call for. */
    fun read(src: Source): TagFile {
        val start = src.read(0, 12)
        if (start.size < 4) throw TagException(TagException.Kind.UNKNOWN, "the file is empty or too short")
        val magic = Bytes.latin1(start, 0, 4)
        return when {
            magic == "fLaC" -> FlacFile.read(src)
            magic == "OggS" -> OggFile.read(src)
            start.size >= 8 && Bytes.latin1(start, 4, 4) in setOf("ftyp", "moov", "mdat", "free", "wide", "skip") ->
                Mp4File.read(src)
            magic.startsWith("ID3") -> {
                // Tras la etiqueta puede venir un FLAC (mal etiquetado) o el MP3 de siempre
                val size = Id3.header(Bytes.exact(src, 0, 10))?.second?.toLong()
                    ?: throw TagException(TagException.Kind.DAMAGED, "a broken ID3v2 header")
                val next = src.read(size, 4)
                if (next.size == 4 && Bytes.latin1(next, 0, 4) == "fLaC") FlacFile.read(src) else Mp3File.read(src)
            }
            else -> Mp3File.read(src)
        }
    }

    /** The extensions of the files the folder view shows. */
    val EXTENSIONS = setOf("mp3", "flac", "ogg", "oga", "opus", "m4a", "m4b", "mp4", "aac", "alac", "m4r")

    fun isAudioName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in EXTENSIONS
}
