// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los géneros numerados de ID3v1 (con las ampliaciones de Winamp), que
 * también usan TCON en ID3v2 («(17)» es «Rock») y el átomo «gnre» de MP4
 * (que cuenta desde 1). Son datos de la norma, no de un programa.
 */
package io.github.nivaca.pytagger

object Genres {
    val NAMES = listOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop", "Jazz", "Metal",
        "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock", "Techno", "Industrial",
        "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack", "Euro-Techno", "Ambient", "Trip-Hop",
        "Vocal", "Jazz+Funk", "Fusion", "Trance", "Classical", "Instrumental", "Acid", "House", "Game",
        "Sound Clip", "Gospel", "Noise", "Alt. Rock", "Bass", "Soul", "Punk", "Space", "Meditative",
        "Instrumental Pop", "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial",
        "Electronic", "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta Rap",
        "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret", "New Wave",
        "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka",
        "Retro", "Musical", "Rock & Roll", "Hard Rock", "Folk", "Folk-Rock", "National Folk", "Swing",
        "Fast-Fusion", "Bebop", "Latin", "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock",
        "Progressive Rock", "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus",
        "Easy Listening", "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music", "Sonata",
        "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam", "Club", "Tango", "Samba",
        "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle", "Duet", "Punk Rock", "Drum Solo",
        "A Cappella", "Euro-House", "Dance Hall", "Goa", "Drum & Bass", "Club-House", "Hardcore Techno",
        "Terror", "Indie", "BritPop", "Afro-Punk", "Polsk Punk", "Beat", "Christian Gangsta Rap",
        "Heavy Metal", "Black Metal", "Crossover", "Contemporary Christian", "Christian Rock", "Merengue",
        "Salsa", "Thrash Metal", "Anime", "JPop", "Synthpop", "Abstract", "Art Rock", "Baroque", "Bhangra",
        "Big Beat", "Breakbeat", "Chillout", "Downtempo", "Dub", "EBM", "Eclectic", "Electro",
        "Electroclash", "Emo", "Experimental", "Garage", "Global", "IDM", "Illbient", "Industro-Goth",
        "Jam Band", "Krautrock", "Leftfield", "Lounge", "Math Rock", "New Romantic", "Nu-Breakz",
        "Post-Punk", "Post-Rock", "Psytrance", "Shoegaze", "Space Rock", "Trop Rock", "World Music",
        "Neoclassical", "Audiobook", "Audio Theatre", "Neue Deutsche Welle", "Podcast", "Indie Rock",
        "G-Funk", "Dubstep", "Garage Rock", "Psybient",
    )

    /** The name of genre number N, or null. */
    fun name(n: Int): String? = NAMES.getOrNull(n)

    /** The number of genre NAME (case ignored), or -1. */
    fun number(name: String): Int = NAMES.indexOfFirst { it.equals(name, ignoreCase = true) }

    /**
     * The genres in the text of a TCON frame: "(17)", "(17)Rock 'n' Roll", "17", "RX", "CR" and plain
     * names, as ID3v2.3 and 2.4 write them; "((" stands for a real "(".
     */
    fun fromTcon(text: String): List<String> {
        val out = mutableListOf<String>()
        // Solo un número, como escribe ID3v2.4
        text.trim().toIntOrNull()?.let { n -> return listOf(name(n) ?: text) }
        when (text) {
            "RX" -> return listOf("Remix")
            "CR" -> return listOf("Cover")
        }
        var rest = text
        while (rest.startsWith("(") && !rest.startsWith("((")) {
            val close = rest.indexOf(')')
            if (close < 0) break
            val ref = rest.substring(1, close)
            val named = when (ref) {
                "RX" -> "Remix"
                "CR" -> "Cover"
                else -> ref.toIntOrNull()?.let { name(it) }
            } ?: break
            out += named
            rest = rest.substring(close + 1)
        }
        // lo que queda es un refinamiento con nombre propio, que sustituye al número si son el mismo género
        if (rest.isNotEmpty()) {
            val plain = if (rest.startsWith("((")) rest.substring(1) else rest
            if (out.isNotEmpty() && out.last().equals(plain, ignoreCase = true)) out.removeAt(out.size - 1)
            out += plain
        }
        return out
    }
}
