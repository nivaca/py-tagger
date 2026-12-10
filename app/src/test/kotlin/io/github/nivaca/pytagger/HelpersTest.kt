// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las herramientas que vienen de las ideas de Kid3: las partes opcionales
 * de los patrones, llenar campos con otros, las listas de pistas pegadas,
 * la numeración con sus opciones, el nombre de una carpeta, las listas de
 * reproducción y el filtro de etiquetas incompletas.
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpersTest {
    private fun tag(format: Format, vararg pairs: Pair<Field, String>): Tag {
        var t = Tag()
        for ((f, v) in pairs) t = Fields.set(format, t, f, listOf(v))
        return t
    }

    @Test fun optionalParts() {
        val v = mapOf(Field.TITLE to "Sonata", Field.COMPOSER to "Scarlatti", Field.TRACK to "3")
        fun name(p: String) = Patterns.format(p, "a.flac") { v[it] ?: "" }
        assertEquals("03 - Sonata (Scarlatti).flac", name("%track% - %title%[ (%composer%)]"))
        // sin compositor, el paréntesis y su espacio se van
        assertEquals("Sonata.flac", name("%title%[ (%conductor%)]"))
        // brackets without placeholders are text
        assertEquals("Sonata [Live].flac", name("%title% [Live]"))
        // all placeholders of a part must have a value
        assertEquals("Sonata.flac", name("%title%[ (%composer%, %conductor%)]"))
        // a value with «%» is not read again
        assertEquals("100%title%", Patterns.expand("%title%") { if (it == Field.TITLE) "100%title%" else "" })
        // a folder (no extension) keeps its dots
        assertEquals("Vol. 2", Patterns.format("%album%", "") { if (it == Field.ALBUM) "Vol. 2" else "" })
    }

    @Test fun fieldsFromFields() {
        val f = Format.FLAC
        val numbered = Helpers.PRESETS[0]
        for (title in listOf("01 Intro", "01 - Intro", "01. Intro", "1) Intro")) {
            val t = Helpers.fill(f, tag(f, Field.TITLE to title), numbered, false)
            assertEquals(title, "1", Helpers.first(f, t, Field.TRACK))
            assertEquals(title, "Intro", Helpers.first(f, t, Field.TITLE))
        }
        // a title without a number is left alone
        assertNull(Helpers.reads(f, tag(f, Field.TITLE to "Intro"), numbered, false))
        // «Artista - Título», with a slash in the artist
        val split = Helpers.fill(f, tag(f, Field.TITLE to "AC/DC - Thunder"), Helpers.PRESETS[1], false)
        assertEquals("AC/DC", Helpers.first(f, split, Field.ARTIST))
        assertEquals("Thunder", Helpers.first(f, split, Field.TITLE))
        // album artist from the artist, only where it is empty
        val both = tag(Format.MP3, Field.ARTIST to "Gould", Field.ALBUM_ARTIST to "Bach")
        assertNull(Helpers.reads(Format.MP3, both, Helpers.PRESETS[2], true))
        val one = Helpers.fill(Format.MP3, tag(Format.MP3, Field.ARTIST to "Gould"), Helpers.PRESETS[2], true)
        assertEquals("Gould", Helpers.first(Format.MP3, one, Field.ALBUM_ARTIST))
        // custom: two fields into one
        val c = Helpers.Fill("%artist%: %album%", listOf("%comment%"))
        val made = Helpers.fill(f, tag(f, Field.ARTIST to "A", Field.ALBUM to "B"), c, false)
        assertEquals("A: B", Helpers.first(f, made, Field.COMMENT))
    }

    @Test fun trackLists() {
        val text = "\n1. Intro (1:02)\n02 - We Only Got This One  3:45\n3) Outro\n\n"
        assertEquals(listOf("Intro", "We Only Got This One", "Outro"), Helpers.titles(text, true))
        assertEquals(listOf("1. Intro (1:02)", "02 - We Only Got This One  3:45", "3) Outro"), Helpers.titles(text, false))
        // numbers that belong to the titles stay, when not every line has one
        assertEquals(listOf("99 Luftballons", "Nur geträumt"), Helpers.titles("99 Luftballons\nNur geträumt", true))
        // vinyl sides and "Track n:"
        assertEquals(listOf("Side", "Other"), Helpers.titles("A1 Side\nB1 Other", true))
        assertEquals(listOf("Uno", "Dos"), Helpers.titles("Track 1: Uno\nTrack 2: Dos", true))
    }

    @Test fun numbering() {
        assertEquals("1" to "3", Helpers.number(Helpers.Numbering(), 0, 3))
        assertEquals("05" to "7", Helpers.number(Helpers.Numbering(start = 5, pad = true), 0, 3))
        assertEquals("007" to "120", Helpers.number(Helpers.Numbering(pad = true), 6, 120))
        val f = Format.MP3
        val t = tag(f, Field.TRACK to "4")
        // only the totals: the number stays
        val totals = Helpers.numbered(f, t, Helpers.Numbering(totalsOnly = true), 0, 9)
        assertEquals("4", Helpers.first(f, totals, Field.TRACK))
        assertEquals("9", Helpers.first(f, totals, Field.TRACK_TOTAL))
        val plain = Helpers.numbered(f, t, Helpers.Numbering(total = false, pad = true), 1, 9)
        assertEquals("02", Helpers.first(f, plain, Field.TRACK))
        assertEquals("", Helpers.first(f, plain, Field.TRACK_TOTAL))
    }

    @Test fun folderNames() {
        val f = Format.FLAC
        val tags = listOf(
            f to tag(f, Field.ALBUM_ARTIST to "Gould", Field.ALBUM to "WTK II", Field.DATE to "1971", Field.ARTIST to "A"),
            f to tag(f, Field.ALBUM_ARTIST to "Gould", Field.ALBUM to "WTK II", Field.DATE to "1971", Field.ARTIST to "B"),
            f to tag(f, Field.ALBUM to "WTK II"),
        )
        assertEquals("Gould - WTK II (1971)", Helpers.folderName("%albumartist% - %album%[ (%year%)]", "x", tags))
        // the artists differ: nothing for it, and its separator goes
        assertEquals("WTK II", Helpers.folderName("%artist% - %album%", "x", tags))
        assertEquals("1971 - Disc 1", Helpers.folderName("%year% - %folder%", "Disc 1", tags))
        assertNull(Helpers.folderName("%genre%", "x", tags))
    }

    @Test fun playlists() {
        val here = listOf("Music", "Bach")
        assertEquals("Disc 1/01.mp3", Helpers.relative(here, listOf("Music", "Bach", "Disc 1"), "01.mp3"))
        assertEquals("01.mp3", Helpers.relative(here, here, "01.mp3"))
        assertEquals("../Mozart/x.ogg", Helpers.relative(here, listOf("Music", "Mozart"), "x.ogg"))
        val text = Helpers.m3u(listOf(Helpers.Track("Disc 1/01.mp3", 62, "Gould - Prelude")))
        assertEquals("#EXTM3U\n#EXTINF:62,Gould - Prelude\nDisc 1/01.mp3\n", text)
        val f = Format.OPUS
        assertEquals("Song", Helpers.shown(f, tag(f, Field.TITLE to "Song"), "x.opus"))
        assertEquals("x", Helpers.shown(f, Tag(), "x.opus"))
    }

    @Test fun incompleteTags() {
        val f = Format.MP4
        assertTrue(Helpers.incomplete(f, tag(f, Field.TITLE to "t")))
        val full = tag(f, Field.TITLE to "t", Field.ARTIST to "a", Field.ALBUM to "b", Field.DATE to "2001",
            Field.TRACK to "1", Field.GENRE to "Jazz")
        assertFalse(Helpers.incomplete(f, full))
    }
}
