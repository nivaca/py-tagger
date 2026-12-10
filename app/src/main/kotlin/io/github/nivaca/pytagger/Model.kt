// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las etiquetas de un archivo, iguales para todos los formatos: una lista
 * de entradas de texto (clave y valor, con las claves propias de cada
 * formato: «TIT2» en ID3, «TITLE» en Vorbis, «©nam» en MP4), las imágenes
 * y lo que el programa no entiende, que se guarda tal cual. Un campo con
 * varios valores es varias entradas con la misma clave.
 */
package io.github.nivaca.pytagger

/** The kinds of file py-tagger knows. */
enum class Format(val label: String) {
    MP3("MP3"), FLAC("FLAC"), OGG_VORBIS("Ogg Vorbis"), OPUS("Opus"), MP4("MP4")
}

/** A text entry: the format's own KEY and one VALUE. HINT keeps how the format stores it (MP4's data type and
 * width), so that it is written back the same way; 0 for plain text. */
data class Item(val key: String, val value: String, val hint: Int = 0)

/** An embedded picture: its TYPE (as ID3 and FLAC number them; 3 is the front cover), MIME type, description and
 * bytes, kept exactly as they came. */
class Picture(val type: Int, val mime: String, val description: String, val data: ByteArray) {
    override fun equals(other: Any?): Boolean = other is Picture && type == other.type && mime == other.mime &&
        description == other.description && data.contentEquals(other.data)

    override fun hashCode(): Int = data.contentHashCode() * 31 + type

    companion object {
        const val FRONT_COVER = 3

        /** The MIME type of image BYTES, from their first bytes ("" if unknown). */
        fun sniff(bytes: ByteArray): String = when {
            bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
            bytes.size >= 8 && bytes[0] == 0x89.toByte() && String(bytes, 1, 3, Charsets.ISO_8859_1) == "PNG" -> "image/png"
            bytes.size >= 6 && String(bytes, 0, 3, Charsets.ISO_8859_1) == "GIF" -> "image/gif"
            bytes.size >= 12 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
                String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte() -> "image/bmp"
            else -> ""
        }
    }
}

/** Something the program keeps without understanding it: KEY names it (an ID3 frame, an MP4 atom), DATA is the
 * whole of it, ready to be written back. It can be deleted, not edited. */
class Opaque(val key: String, val data: ByteArray) {
    override fun equals(other: Any?): Boolean = other is Opaque && key == other.key && data.contentEquals(other.data)
    override fun hashCode(): Int = key.hashCode() * 31 + data.contentHashCode()
}

/** The tags of a file: text ITEMS in their order, PICTURES, and OPAQUE things kept as they are. */
data class Tag(
    val items: List<Item> = emptyList(),
    val pictures: List<Picture> = emptyList(),
    val opaque: List<Opaque> = emptyList(),
) {
    /** The values under KEY, in order. */
    fun values(key: String, ignoreCase: Boolean = false): List<String> =
        items.filter { it.key.equals(key, ignoreCase) }.map { it.value }

    /** A copy with KEY holding VALUES, at the place of its first entry (or at the end); none removes it. */
    fun with(key: String, values: List<String>, ignoreCase: Boolean = false, hint: Int = -1): Tag {
        val first = items.indexOfFirst { it.key.equals(key, ignoreCase) }
        // (se conserva la forma de guardarlo que tenía la entrada vieja)
        val oldHint = items.getOrNull(first)?.hint ?: 0
        val rest = items.filterNot { it.key.equals(key, ignoreCase) }.toMutableList()
        val fresh = values.filter { it.isNotEmpty() }.map { Item(key, it, if (hint >= 0) hint else oldHint) }
        val at = if (first < 0) rest.size else items.subList(0, first).count { !it.key.equals(key, ignoreCase) }
        rest.addAll(at, fresh)
        return copy(items = rest)
    }
}

/** The file a codec read: what kind it is, its tags, where its audio lies, and what it says of the sound. */
abstract class TagFile(val format: Format) {
    /** The tags as they were read. */
    abstract val tag: Tag

    /** The layout: everything before the audio is the head, everything after it the tail. */
    abstract val audioStart: Long
    abstract val audioEnd: Long

    /** A short line on the sound ("44.1 kHz · stereo · 320 kb/s"), when the codec knows it. */
    open val info: AudioInfo? = null

    /** A note on the tags as read ("ID3v2.4"), for the advanced view. */
    open val version: String = format.label

    /** The new head and tail for TAG, with the OPTIONS of the settings. The audio between them stays as it is. */
    abstract fun build(src: Source, tag: Tag, options: Options): Rebuild

    /** Ogg: the sequence number of the first audio page; -1 elsewhere. */
    open val audioSequence: Int = -1

    /** What makes the audio, read again, the same: by default its bytes. */
    open fun audioDigest(src: Source): ByteArray = Bytes.digest(src, audioStart, audioEnd)
}

/** Facts of the sound, for the screen; 0 where unknown. */
data class AudioInfo(val rate: Int, val channels: Int, val bitrate: Int, val seconds: Double, val bits: Int = 0)

/** What the settings say about writing. */
data class Options(
    // the ID3v2 version written in MP3 files: 3 or 4
    val id3Version: Int = 3,
    // bytes of padding left for the next edit, when a file has to grow
    val padding: Int = 4096,
)

/** A new head and tail for a file. RENUMBER, for Ogg, gives the serial of the stream and the first sequence number
 * of its audio pages, when they have to be numbered again; null when they stay as they are. */
class Rebuild(val head: ByteArray, val tail: ByteArray, val renumber: Renumber? = null)

/** Ogg: the pages of stream SERIAL after the head are numbered from FIRST (if they are not already). */
data class Renumber(val serial: Int, val first: Int)

/** A file whose tags py-tagger cannot read or write: KIND says why, for the screen; DETAIL is the technical
 * part, in English. */
class TagException(val kind: Kind, detail: String) : Exception(detail) {
    enum class Kind {
        // no es un formato conocido
        UNKNOWN,
        // the file is cut or broken
        DAMAGED,
        // una variante que el programa no escribe
        UNSUPPORTED,
        // something too big for the format
        TOO_BIG,
    }
}

/** Shorthands for the codecs. */
fun damaged(detail: String): Nothing = throw TagException(TagException.Kind.DAMAGED, detail)
fun unsupported(detail: String): Nothing = throw TagException(TagException.Kind.UNSUPPORTED, detail)
