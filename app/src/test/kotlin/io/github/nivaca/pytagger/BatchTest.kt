// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que se hace con varios archivos y no depende de Android: los
 * patrones que leen las carpetas de encima, y buscar y reemplazar (con
 * los cambios de mayúsculas).
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.regex.PatternSyntaxException

class BatchTest {
    private val dirs = listOf("Music", "The Quiet Pines", "Harbour Lights")

    @Test fun patternsReadFolders() {
        val m = Patterns.parse("%artist%/%album%/%track% - %title%", "01 - Low Tide at Noon.flac", dirs)!!
        assertEquals("The Quiet Pines", m[Field.ARTIST])
        assertEquals("Harbour Lights", m[Field.ALBUM])
        assertEquals("1", m[Field.TRACK])
        assertEquals("Low Tide at Noon", m[Field.TITLE])
        // only the nearest folder
        assertEquals("Harbour Lights", Patterns.parse("%album%/%title%", "Song.mp3", dirs)!![Field.ALBUM])
        // more folders than there are: no match
        assertNull(Patterns.parse("%genre%/%artist%/%album%/%year%/%title%", "Song.mp3", dirs))
        // un marcador no cruza de una carpeta a otra
        assertNull(Patterns.parse("%album%/%title%", "Song.mp3", listOf("A", "")))
        assertEquals(2, Patterns.levels("%artist%/%album%/%title%"))
        assertEquals("Harbour Lights/Song.mp3", Patterns.subject("%album%/%title%", "Song.mp3", dirs))
        assertEquals("Song.mp3", Patterns.subject("%title%", "Song.mp3", dirs))
        // sin «/», lo de siempre
        assertEquals("Song", Patterns.parse("%title%", "Song.mp3", dirs)!![Field.TITLE])
    }

    @Test fun caseChanges() {
        val s = "the WIND in the willows (live at «la scala»)"
        assertEquals("The Wind In The Willows (Live At «La Scala»)", Replace.case(s, CaseChange.TITLE))
        assertEquals("The wind in the willows (live at «la scala»)", Replace.case(s, CaseChange.SENTENCE))
        assertEquals(s.lowercase(), Replace.case(s, CaseChange.LOWER))
        assertEquals(s.uppercase(), Replace.case(s, CaseChange.UPPER))
        assertSame(s, Replace.case(s, CaseChange.KEEP))
        // an apostrophe does not start a word; a hyphen does
        assertEquals("Don't Stop Me-Now", Replace.case("DON'T STOP ME-NOW", CaseChange.TITLE))
        assertEquals("¿Dónde Está?", Replace.case("¿dónde está?", CaseChange.TITLE))
        assertEquals("123 Abc", Replace.case("123 ABC", CaseChange.SENTENCE))
    }

    @Test fun rules() {
        assertEquals("Live at home", Rule("LIVE", "Live").apply("live at home"))
        // con «Distinguir mayúsculas», solo lo igual
        assertEquals("live at home", Rule("LIVE", "Live", matchCase = true).apply("live at home"))
        // un texto normal no es una expresión: el punto y el dólar son lo que son
        assertEquals("Vol 2 $", Rule("Vol. 2", "Vol 2").apply("Vol. 2 $"))
        assertEquals("a.b", Rule("x", "$1").apply("a.b"))
        assertEquals("Pines, The", Rule("^(The) (.+)$", "$2, $1", regex = true).apply("The Pines"))
        assertEquals("Tide", Rule("", "", case = CaseChange.TITLE).apply("tide"))
        try {
            Rule("(", "", regex = true).check()
            error("a bad expression should not compile")
        } catch (_: PatternSyntaxException) {
        }
    }

    @Test fun replaceInTags() {
        val tag = Tag(listOf(Item("TITLE", "low tide (remastered)"), Item("ARTIST", "the quiet pines"),
            Item("ARTIST", "guest (remastered)"), Item("TRACKNUMBER", "3"), Item("COMMENT", "keep (remastered)")))
        val rule = Rule(" (remastered)", "", case = CaseChange.TITLE)
        val t = Replace.tag(Format.FLAC, tag, Replace.TEXT_FIELDS, rule)
        assertEquals(listOf("Low Tide"), t.values("TITLE"))
        assertEquals(listOf("The Quiet Pines", "Guest"), t.values("ARTIST"))
        // ni los números ni los comentarios entran en «todos los campos de texto»
        assertEquals(listOf("3"), t.values("TRACKNUMBER"))
        assertEquals(listOf("keep (remastered)"), t.values("COMMENT"))
        // un campo que queda vacío se quita
        val gone = Replace.tag(Format.FLAC, tag, listOf(Field.TITLE), Rule("low tide (remastered)", ""))
        assertEquals(emptyList<String>(), gone.values("TITLE"))
        // nada que cambiar: las mismas etiquetas
        assertEquals(tag, Replace.tag(Format.FLAC, tag, listOf(Field.ALBUM), rule))
        // MP3: the same through ID3 frames
        val mp3 = Fields.set(Format.MP3, Tag(), Field.TITLE, listOf("one (remastered)"))
        assertEquals(listOf("One"), Fields.get(Format.MP3, Replace.tag(Format.MP3, mp3, Replace.TEXT_FIELDS, rule), Field.TITLE))
    }

    @Test fun naturalOrder() {
        val c = Natural(java.text.Collator.getInstance(java.util.Locale.ENGLISH))
        val sorted = listOf("Fugue No.10", "Fugue No.2", "fugue No.1", "Fugue No. 6", "10 - B", "2 - A", "02 - A", "Fugue")
            .sortedWith(c)
        assertEquals(listOf("2 - A", "02 - A", "10 - B", "Fugue", "fugue No.1", "Fugue No.2", "Fugue No. 6", "Fugue No.10"), sorted)
    }
}
