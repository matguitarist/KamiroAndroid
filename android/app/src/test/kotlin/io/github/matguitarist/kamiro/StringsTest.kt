package io.github.matguitarist.kamiro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Every text has its French, with the same values to fill in. */
class StringsTest {
    private fun texts(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        return listOf("string", "plurals").flatMap { tag ->
            val all = root.getElementsByTagName(tag)
            (0 until all.length).map { all.item(it) as Element }
        }.filter { it.getAttribute("translatable") != "false" }.associate { it.getAttribute("name") to it.textContent }
    }

    @Test fun frenchIsComplete() {
        val english = texts("values")
        val french = texts("values-fr")
        assertEquals(english.keys, french.keys)
        val holes = Regex("%(\\d\\$)?,?[sd]")
        english.forEach { (name, text) ->
            assertEquals(name, holes.findAll(text).map { it.value }.toSet(), holes.findAll(french.getValue(name)).map { it.value }.toSet())
        }
    }

    @Test fun frenchSpacing() = texts("values-fr").forEach { (name, text) ->
        assertTrue("$name: a no-break space goes before : ; ! ?", Regex(" [:;!?]").find(text) == null)
    }
}
