// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las etiquetas de cada formato, escritas y leídas otra vez: por
 * py-tagger, por mutagen y, del sonido, por ffmpeg, que debe decodificar
 * exactamente lo mismo que antes. Cada muestra es un segundo de seno,
 * hecho con ffmpeg.
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatsTest {
    private val samples = listOf("sine.mp3", "sine-v24.mp3", "bare.mp3", "sine.flac", "sine.ogg", "sine.opus",
        "sine.m4a", "sine-faststart.m4a", "sine-alac.m4a")

    // the keys mutagen gives each field, by format
    private fun mutagenKey(format: Format, field: Field): String = when (format) {
        Format.MP3 -> if (field == Field.COMMENT) "COMM::eng" else field.id3
        Format.MP4 -> field.mp4
        else -> field.vorbis
    }

    private val values = mapOf(
        Field.TITLE to listOf("Ñandú — 東京"),
        Field.ARTIST to listOf("First", "Second"),
        Field.ALBUM to listOf("An album"),
        Field.DATE to listOf("2024-05-17"),
        Field.GENRE to listOf("Folk"),
        Field.COMMENT to listOf("Two lines\nof comment"),
        Field.COMPOSER to listOf("Someone"),
        Field.CONDUCTOR to listOf("A conductor"),
        Field.BPM to listOf("120"),
    )

    private fun fill(f: TagFile, tag: Tag): Tag {
        var t = tag
        for ((field, v) in values) t = Fields.set(f.format, t, field, v)
        t = Fields.set(f.format, t, Field.TRACK, listOf("3"))
        t = Fields.set(f.format, t, Field.TRACK_TOTAL, listOf("12"))
        return t.copy(pictures = listOf(Picture(3, "image/jpeg", "Front", Tools.bytes("cover.jpg"))))
    }

    @Test fun readsEverySample() {
        for (name in samples) {
            val f = Tools.read(Tools.sample(name))
            val info = f.info!!
            assertTrue(name, info.seconds in 0.9..1.2)
            assertTrue(name, info.channels == 1)
            // (bare.mp3 and the ALAC sample have no title)
            if (name != "bare.mp3" && name != "sine-alac.m4a") assertTrue(name, Fields.get(f.format, f.tag, Field.TITLE).isNotEmpty())
        }
    }

    @Test fun writesAndReadsBack() {
        for (name in samples) {
            val file = Tools.sample(name)
            val sound = Tools.decoded(file)
            Tools.edit(file) { f, t -> fill(f, t) }
            val again = Tools.read(file)
            for ((field, v) in values) {
                // ID3v2.3 keeps several values joined by "/"
                val want = if (again.format == Format.MP3 && v.size > 1) listOf(v.joinToString("/")) else v
                assertEquals("$name $field", want, Fields.get(again.format, again.tag, field))
            }
            assertEquals(name, listOf("3"), Fields.get(again.format, again.tag, Field.TRACK))
            assertEquals(name, listOf("12"), Fields.get(again.format, again.tag, Field.TRACK_TOTAL))
            assertEquals(name, 1, again.tag.pictures.size)
            assertArrayEquals(name, Tools.bytes("cover.jpg"), again.tag.pictures[0].data)
            // Lo mismo, visto por mutagen
            assertEquals(name, values[Field.TITLE], Tools.mutagenValues(file, mutagenKey(again.format, Field.TITLE)))
            assertEquals(name, values[Field.COMPOSER], Tools.mutagenValues(file, mutagenKey(again.format, Field.COMPOSER)))
            assertEquals(name, 1, Tools.mutagen(file).getInt("pictures"))
            // y el sonido, idéntico
            assertEquals(name, sound, Tools.decoded(file))
        }
    }

    @Test fun undoGivesBackTheSameBytes() {
        for (name in samples) {
            val file = Tools.sample(name)
            val original = file.readBytes()
            val undo = Tools.edit(file) { f, t -> fill(f, t) }
            assertFalse(name, original.contentEquals(file.readBytes()))
            Tools.open(file) { Saver.restore(it, undo, Tools.dir) }
            assertArrayEquals(name, original, file.readBytes())
        }
    }

    @Test fun paddingKeepsTheAudioInPlace() {
        for (name in samples) {
            val file = Tools.sample(name)
            // la primera vez crece (y deja relleno); la segunda, con menos, cabe
            Tools.edit(file) { f, t -> fill(f, t) }
            val f = Tools.read(file)
            val start = f.audioStart
            val sound = Tools.decoded(file)
            Tools.edit(file) { g, t -> Fields.set(g.format, t, Field.TITLE, listOf("Short")).copy(pictures = emptyList()) }
            val g = Tools.read(file)
            assertEquals(name, start, g.audioStart)
            assertEquals(name, listOf("Short"), Fields.get(g.format, g.tag, Field.TITLE))
            assertEquals(name, sound, Tools.decoded(file))
        }
    }

    @Test fun bigPicturesMoveTheAudio() {
        // A picture of 300 KB: more than any padding, and Ogg needs several pages
        val big = Tools.bytes("cover.jpg") + ByteArray(300_000) { (it * 7).toByte() }
        for (name in samples) {
            val file = Tools.sample(name)
            val sound = Tools.decoded(file)
            Tools.edit(file) { _, t -> t.copy(pictures = listOf(Picture(3, "image/jpeg", "", big))) }
            val again = Tools.read(file)
            assertArrayEquals(name, big, again.tag.pictures.single().data)
            assertEquals(name, sound, Tools.decoded(file))
            assertEquals(name, 1, Tools.mutagen(file).getInt("pictures"))
        }
    }

    @Test fun id3Versions() {
        val file = Tools.sample("sine.mp3")
        Tools.edit(file, Options(id3Version = 4)) { f, t -> Fields.set(f.format, t, Field.DATE, listOf("2001-02-03T04:05")) }
        assertEquals("2.4", Tools.mutagen(file).getString("version"))
        // (mutagen shows the "T" as a space)
        assertEquals(listOf("2001-02-03 04:05"), Tools.mutagenValues(file, "TDRC"))
        // Back to 2.3: the date goes into TYER, TDAT and TIME, and reads the same
        Tools.edit(file, Options(id3Version = 3)) { _, t -> t }
        assertEquals("2.3", Tools.mutagen(file).getString("version"))
        val f = Tools.read(file)
        assertEquals(listOf("2001-02-03T04:05"), Fields.get(f.format, f.tag, Field.DATE))
        assertEquals("ID3v2.3", f.version)
    }

    @Test fun id3v1IsKeptUpToDate() {
        val file = Tools.sample("sine-v24.mp3")
        Tools.edit(file) { f, t -> Fields.set(f.format, t, Field.TITLE, listOf("New title")) }
        val b = file.readBytes()
        val v1 = b.copyOfRange(b.size - 128, b.size)
        assertEquals("TAG", String(v1, 0, 3, Charsets.ISO_8859_1))
        assertEquals("New title", String(v1, 3, 30, Charsets.ISO_8859_1).trimEnd('\u0000'))
        // y un archivo sin ID3v1 no lo gana
        val other = Tools.sample("sine.mp3")
        Tools.edit(other) { f, t -> Fields.set(f.format, t, Field.TITLE, listOf("New title")) }
        val c = other.readBytes()
        assertFalse(String(c, c.size - 128, 3, Charsets.ISO_8859_1) == "TAG")
    }

    @Test fun rawItemsAreKept() {
        // Unknown keys of each format survive a save of other fields
        for (name in listOf("sine.mp3", "sine.flac", "sine.ogg", "sine.m4a")) {
            val file = Tools.sample(name)
            val key = when {
                name.endsWith("mp3") -> "TXXX:MOOD"
                name.endsWith("m4a") -> "----:com.apple.iTunes:MOOD"
                else -> "MOOD"
            }
            Tools.edit(file) { _, t -> t.with(key, listOf("Calm")) }
            Tools.edit(file) { f, t -> Fields.set(f.format, t, Field.ALBUM, listOf("X")) }
            val f = Tools.read(file)
            assertEquals(name, listOf("Calm"), f.tag.values(key))
        }
    }

    @Test fun removingEverything() {
        for (name in samples) {
            val file = Tools.sample(name)
            val sound = Tools.decoded(file)
            Tools.edit(file) { _, _ -> Tag() }
            val f = Tools.read(file)
            assertTrue(name, f.tag.items.isEmpty() && f.tag.pictures.isEmpty())
            assertEquals(name, sound, Tools.decoded(file))
        }
    }
}
