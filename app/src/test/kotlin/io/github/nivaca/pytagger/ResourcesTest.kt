// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Lo que debe ir de la mano: cada texto de la ventana en inglés y en
 * español, con las mismas partes (%1$d...), los plurales y las listas, y
 * las licencias en LICENSES/ y en docs/THIRD-PARTY.md.
 */
package io.github.nivaca.pytagger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ResourcesTest {
    // (las pruebas corren en app/; LICENSES/ y docs/ están un nivel más arriba)
    private val root = File("..").canonicalFile

    private fun read(path: String) = File(root, "app/src/main/res/$path").readText()

    /** {name: text} of a strings.xml. */
    private fun strings(path: String): Map<String, String> =
        Regex("""<string name="([a-z0-9_]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(read(path)).associate { it.groupValues[1] to it.groupValues[2] }

    /** {name: [its items]} of the plurals, or of the string arrays, of a strings.xml. */
    private fun groups(path: String, tag: String): Map<String, List<String>> =
        Regex("""<$tag name="([a-z0-9_]+)"[^>]*>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(read(path)).associate { m ->
                m.groupValues[1] to Regex("""<item[^>]*>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL)
                    .findAll(m.groupValues[2]).map { it.groupValues[1] }.toList()
            }

    // the parts to fill in of a text
    private val parts = Regex("""%\d\$[a-z]""")
    private fun parts(text: String) = parts.findAll(text).map { it.value }.toSet()

    @Test fun everyTextInSpanish() {
        val en = strings("values/strings.xml") - "app_name"
        val es = strings("values-es/strings.xml")
        assertEquals(en.keys, es.keys)
        // the same parts to fill in, in both
        for ((k, v) in en) assertEquals(k, parts(v), parts(es.getValue(k)))
    }

    @Test fun pluralsAndListsInSpanish() {
        val en = groups("values/strings.xml", "plurals")
        val es = groups("values-es/strings.xml", "plurals")
        assertEquals(en.keys, es.keys)
        for ((k, items) in en) {
            // ninguna forma del español pide algo que el inglés no da, y la última ("other") lo usa todo
            val want = items.flatMap { parts(it) }.toSet()
            for (item in es.getValue(k)) assertTrue(k, want.containsAll(parts(item)))
            assertEquals(k, want, parts(es.getValue(k).last()))
        }
        // las listas, del mismo largo: un tipo de imagen es su posición
        val a = groups("values/strings.xml", "string-array")
        val b = groups("values-es/strings.xml", "string-array")
        assertEquals(a.keys, b.keys)
        for ((k, items) in a) assertEquals(k, items.size, b.getValue(k).size)
        assertEquals(21, a.getValue("picture_types").size)
    }

    @Test fun licencesAreListedAndShipped() {
        val thirdParty = File(root, "docs/THIRD-PARTY.md").readText()
        val terceros = File(root, "docs/TERCEROS_es.md").readText()
        for (c in Licenses.components) {
            for (f in c.files) assertTrue(f, File(root, "LICENSES/$f").isFile)
            if (c.url.endsWith("/py-tagger")) continue
            assertTrue(c.name, thirdParty.contains(c.name))
            assertTrue(c.name, thirdParty.contains(c.version))
            assertTrue(c.version, terceros.contains(c.version))
        }
    }
}
