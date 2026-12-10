// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que la app guarda entre una vez y otra (los ajustes, el último
 * guardado para deshacerlo) y la lista de cambios que se confirma antes
 * de guardar.
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StateTest {
    @Test fun settingsRoundTrip() {
        val s = Settings(id3Version = 4, confirm = false, keepDates = false, fromName = "%title%", toName = "%artist% - %title%")
        assertEquals(s, Settings.fromJson(s.toJson()))
        assertEquals(4, s.options.id3Version)
    }

    @Test fun badSettingsGiveDefaults() {
        assertEquals(Settings(), Settings.fromJson(null))
        assertEquals(Settings(), Settings.fromJson("not json"))
        // a wrong version, a blank pattern and a wrong type: each one at its default
        val s = Settings.fromJson("""{"id3_version": 7, "from_name": " ", "confirm": "yes", "keep_dates": false}""")
        assertEquals(Settings(keepDates = false), s)
    }

    private fun tempDir(): File = Files.createTempDirectory("py-tagger-history").toFile().also { it.deleteOnExit() }

    @Test fun historyKeepsTheLastSave() {
        val h = History(File(tempDir(), "undo"))
        assertTrue(h.isEmpty())
        val a = Saved("content://a", "a.mp3", Undo(byteArrayOf(1, 2, 3), byteArrayOf(), null), byteArrayOf(0x0f, -1), 1234L)
        val b = Saved("content://b", "b.ogg", Undo(byteArrayOf(9), byteArrayOf(8, 7), Renumber(42, 3)), byteArrayOf(5), 0L)
        h.record(listOf(a, b), listOf(Renamed("content://c", "old.flac", "new.flac")))
        val (saved, renamed) = h.load()
        assertEquals(2, saved.size)
        assertEquals("a.mp3", saved[0].name)
        assertArrayEquals(byteArrayOf(1, 2, 3), saved[0].undo.head)
        assertArrayEquals(byteArrayOf(0x0f, -1), saved[0].digest)
        assertEquals(1234L, saved[0].modified)
        assertEquals(null, saved[0].undo.renumber)
        assertArrayEquals(byteArrayOf(8, 7), saved[1].undo.tail)
        assertEquals(42, saved[1].undo.renumber!!.serial)
        assertEquals(3, saved[1].undo.renumber!!.first)
        assertEquals(listOf(Renamed("content://c", "old.flac", "new.flac")), renamed)
        assertEquals(3, h.count())

        // a new save forgets the one before
        h.record(listOf(b), emptyList())
        assertEquals(1, h.load().first.size)
        assertEquals(1, h.count())
        h.clear()
        assertTrue(h.isEmpty())
        assertEquals(0, h.count())
    }

    @Test fun brokenHistoryUndoesNothing() {
        val dir = tempDir()
        File(dir, "index.json").writeText("{\"files\": [{\"uri\": 1}]")
        val (saved, renamed) = History(dir).load()
        assertTrue(saved.isEmpty() && renamed.isEmpty())
    }

    @Test fun diffsSayWhatChanges() {
        val file = FileSource(Tools.sample("sine.flac")).use { Codecs.read(it) }
        val before = file.tag
        // nothing changed: an empty diff
        assertTrue(Diffs.of(file.format, before, before).empty)

        var after = Fields.set(file.format, before, Field.ALBUM, listOf("New album"))
        after = Fields.set(file.format, after, Field.GENRE, listOf("Folk", "Jazz"))
        after = after.copy(pictures = listOf(Picture(3, "image/jpeg", "", Tools.bytes("cover.jpg"))))
        after = after.with("MOOD", listOf("Calm"))
        val d = Diffs.of(file.format, before, after)
        assertEquals(listOf(Field.ALBUM, Field.GENRE), d.fields.map { it.first })
        assertEquals("New album", d.fields[0].third)
        assertEquals("Folk / Jazz", d.fields[1].third)
        assertEquals(PictureChange.ADDED, d.pictures)
        assertEquals(1, d.others)

        // and back: the picture removed
        val back = Diffs.of(file.format, after, after.copy(pictures = emptyList()))
        assertEquals(PictureChange.REMOVED, back.pictures)
        assertTrue(back.fields.isEmpty() && back.others == 0)
    }
}
