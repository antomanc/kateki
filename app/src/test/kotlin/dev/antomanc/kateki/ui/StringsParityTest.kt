package dev.antomanc.kateki.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every translatable key exists in English and Italian, with the same format arguments. */
class StringsParityTest {
    private val res = File("src/main/res")

    private fun load(dir: String): Map<String, String> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml"))
        val nodes = document.documentElement.childNodes
        return (0 until nodes.length)
            .mapNotNull { nodes.item(it) as? Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { element ->
                val key = "${element.tagName}/${element.getAttribute("name")}"
                key to element.textContent
            }
    }

    private fun formatArgs(text: String) =
        Regex("%(\\d+\\$)?[sd]")
            .findAll(text)
            .map { it.value }
            .sorted()
            .toList()

    @Test
    fun `english and italian define the same keys`() {
        val english = load("values")
        val italian = load("values-it")
        assertThat(italian.keys).containsExactlyElementsIn(english.keys)
    }

    @Test
    fun `format arguments match across languages`() {
        val english = load("values")
        val italian = load("values-it")
        english.forEach { (key, text) ->
            assertWithMessage(key).that(formatArgs(italian.getValue(key))).isEqualTo(formatArgs(text))
        }
    }
}
