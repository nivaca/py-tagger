// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los casos raros de cada formato, armados a mano: ID3v2.2, la
 * desincronización, los marcos comprimidos, los tamaños mal escritos de
 * algunos programas en 2.4, UTF-16; el CRC de las páginas Ogg
 * renumeradas; FLAC comprobado con el programa flac. Y los campos y los
 * patrones de nombres.
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.util.zip.Deflater

class DetailsTest {
    // MPEG audio without tags, to put after a tag made by hand
    private val mp3Audio: ByteArray by lazy { Tools.bytes("bare.mp3") }

    // An ID3v2 tag of version MAJOR with FLAGS around BODY (frames already made)
    private fun tag(major: Int, flags: Int, body: ByteArray): ByteArray =
        Out().latin1("ID3").byte(major).byte(0).byte(flags).bytes(Bytes.syncsafeBytes(body.size)).bytes(body).toByteArray()

    private fun frame23(id: String, body: ByteArray, flags: Int = 0) =
        Out().latin1(id).be32(body.size.toLong()).be16(flags).bytes(body).toByteArray()

    private fun read(bytes: ByteArray): TagFile = Codecs.read(MemorySource(bytes))

    @Test fun id3v22() {
        val title = Out().byte(0).latin1("Old one").toByteArray()
        val pic = Out().byte(0).latin1("PNG").byte(3).latin1("d").byte(0).bytes(Tools.bytes("cover.png")).toByteArray()
        val body = Out().latin1("TT2").be24(title.size).bytes(title).latin1("PIC").be24(pic.size).bytes(pic)
            // un marco que 2.3 no tiene: se pierde
            .latin1("XYZ").be24(1).byte(0).toByteArray()
        val f = read(tag(2, 0, body) + mp3Audio)
        assertEquals(listOf("Old one"), f.tag.values("TIT2"))
        assertEquals("image/png", f.tag.pictures.single().mime)
        assertArrayEquals(Tools.bytes("cover.png"), f.tag.pictures.single().data)
    }

    @Test fun id3Unsynchronised() {
        val text = Out().byte(0).latin1("A").byte(0xFF).byte(0xE0).latin1("B").toByteArray()
        // la desincronización mete un 00 tras cada FF
        val frame = frame23("TIT2", text)
        val unsync = Out()
        for (b in frame) {
            unsync.byte(b.toInt() and 0xFF)
            if (b == 0xFF.toByte()) unsync.byte(0)
        }
        val f = read(tag(3, 0x80, unsync.toByteArray()) + mp3Audio)
        assertEquals(listOf("AÿàB"), f.tag.values("TIT2"))
    }

    @Test fun id3Compressed() {
        val text = Out().byte(0).latin1("Compressed title").toByteArray()
        val d = Deflater()
        d.setInput(text)
        d.finish()
        val buf = ByteArray(200)
        val n = d.deflate(buf)
        val body = Bytes.be32Bytes(text.size.toLong()) + buf.copyOf(n)
        val f = read(tag(3, 0, frame23("TIT2", body, flags = 0x0080)) + mp3Audio)
        assertEquals(listOf("Compressed title"), f.tag.values("TIT2"))
    }

    @Test fun id3v24WithPlainSizes() {
        // Some programs wrote 2.4 frame sizes as plain integers: 200 is C8, not syncsafe
        val long = "x".repeat(199)
        val body = frame23("TIT2", Out().byte(0).latin1(long).toByteArray()) +
            frame23("TPE1", Out().byte(0).latin1("Artist").toByteArray())
        val f = read(tag(4, 0, body) + mp3Audio)
        assertEquals(listOf(long), f.tag.values("TIT2"))
        assertEquals(listOf("Artist"), f.tag.values("TPE1"))
    }

    @Test fun id3Utf16AndGenres() {
        val title = Out().byte(1).bytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte())).bytes("Ünïcode".toByteArray(Charsets.UTF_16LE))
            .toByteArray()
        val genre = Out().byte(0).latin1("(17)(31)").toByteArray()
        val f = read(tag(3, 0, frame23("TIT2", title) + frame23("TCON", genre)) + mp3Audio)
        assertEquals(listOf("Ünïcode"), f.tag.values("TIT2"))
        assertEquals(listOf("Rock", "Trance"), f.tag.values("TCON"))
        assertEquals(listOf("Rock 'n' Roll"), Genres.fromTcon("(78)Rock 'n' Roll").takeLast(1))
        assertEquals(listOf("Rock"), Genres.fromTcon("17"))
    }

    @Test fun oggPagesAreValid() {
        for (name in listOf("sine.ogg", "sine.opus")) {
            val file = Tools.sample(name)
            // una imagen grande: varias páginas de cabecera, y el audio numerado otra vez
            Tools.edit(file) { _, t -> t.copy(pictures = listOf(Picture(3, "image/png", "", ByteArray(200_000) { it.toByte() }))) }
            val b = file.readBytes()
            var pos = 0
            var seq = 0
            while (pos < b.size) {
                val page = OggPage.read(MemorySource(b), pos.toLong())!!
                val bytes = b.copyOfRange(pos, page.end.toInt())
                val stored = Bytes.le32(bytes, 22)
                ByteArray(4).copyInto(bytes, 22)
                assertEquals("$name page $seq", stored, OggPage.crc(bytes).toLong() and 0xFFFFFFFFL)
                assertEquals(name, seq, page.sequence)
                seq++
                pos = page.end.toInt()
            }
            assertTrue(name, seq > 4)
        }
    }

    @Test fun flacStaysValid() {
        val file = Tools.sample("sine.flac")
        Tools.edit(file) { f, t -> Fields.set(f.format, t, Field.TITLE, listOf("x".repeat(10000))) }
        val ok = try {
            val p = ProcessBuilder("flac", "-t", "-s", file.path).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            p.waitFor() == 0
        } catch (_: java.io.IOException) {
            Assume.assumeTrue("flac is not installed", false); false
        }
        assertTrue(ok)
    }

    @Test fun vorbisTrackTotals() {
        // TRACKNUMBER «3/12» y TOTALTRACKS se leen; se escriben TRACKNUMBER y TRACKTOTAL
        var t = Tag(listOf(Item("TRACKNUMBER", "3/12"), Item("TOTALTRACKS", "13")))
        assertEquals(listOf("3"), Fields.get(Format.FLAC, t, Field.TRACK))
        assertEquals(listOf("13"), Fields.get(Format.FLAC, t, Field.TRACK_TOTAL))
        t = Fields.set(Format.FLAC, t, Field.TRACK, listOf("4"))
        assertEquals(listOf(Item("TRACKNUMBER", "4"), Item("TRACKTOTAL", "13")), t.items)
        // in ID3, one frame for both
        var i = Tag(listOf(Item("TRCK", "3/12")))
        i = Fields.set(Format.MP3, i, Field.TRACK_TOTAL, listOf("20"))
        assertEquals(listOf("3/20"), i.values("TRCK"))
        i = Fields.set(Format.MP3, i, Field.TRACK_TOTAL, emptyList())
        assertEquals(listOf("3"), i.values("TRCK"))
    }

    @Test fun id3Comments() {
        // The comment of the editor is the one without description; iTunes' own stay apart
        var t = Tag(listOf(Item("COMM:iTunNORM:eng", "0000"), Item("COMM::eng", "Hi")))
        assertEquals(listOf("Hi"), Fields.get(Format.MP3, t, Field.COMMENT))
        t = Fields.set(Format.MP3, t, Field.COMMENT, listOf("Bye"))
        assertEquals(listOf("0000"), t.values("COMM:iTunNORM:eng"))
        assertEquals(listOf("Bye"), t.values("COMM::eng"))
    }

    @Test fun patterns() {
        val m = Patterns.parse("%track% - %artist% - %title%", "03 - Somebody - A song - live.mp3")!!
        assertEquals("3", m[Field.TRACK])
        assertEquals("Somebody", m[Field.ARTIST])
        assertEquals("A song - live", m[Field.TITLE])
        assertNull(Patterns.parse("%track%. %title%", "No number.mp3"))
        assertEquals(listOf("nope"), Patterns.unknown("%nope% %title%"))
        val name = Patterns.format("%track% %artist%: %title%", "old.flac") { f ->
            when (f) { Field.TRACK -> "7"; Field.ARTIST -> "AC/DC"; Field.TITLE -> "What?"; else -> "" }
        }
        assertEquals("07 AC_DC_ What_.flac", name)
        assertNull(Patterns.format("%title%", "a.mp3") { "" })
        // los separadores de un campo vacío se van
        assertEquals("Song.mp3", Patterns.format("%track% - %title%", "a.mp3") { f -> if (f == Field.TITLE) "Song" else "" })
        assertEquals("A - Song.mp3", Patterns.format("%artist% - %album% - %title%", "a.mp3") { f ->
            when (f) { Field.ARTIST -> "A"; Field.TITLE -> "Song"; else -> "" } })
    }

    @Test fun imageSizes() {
        assertEquals(Triple(64, 64, 24), Images.size(Tools.bytes("cover.jpg")))
        assertEquals(32, Images.size(Tools.bytes("cover.png")).first)
    }

    @Test fun notAudio() {
        val e = try { read("hello, this is text".toByteArray()); null } catch (e: TagException) { e }
        assertEquals(TagException.Kind.UNKNOWN, e?.kind)
    }
}
