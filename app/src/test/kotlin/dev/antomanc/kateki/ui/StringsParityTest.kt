package dev.antomanc.kateki.ui

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every translatable key exists in English and in every translation, with the same format arguments. */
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
            .distinct() // a language with more plural quantities (French adds `many`) repeats the arguments
            .sorted()
            .toList()

    private val locales = listOf("values-it", "values-es", "values-fr", "values-de", "values-pt-rBR")

    @Test
    fun `every language defines the same keys as english`() {
        val english = load("values")
        locales.forEach { dir ->
            assertWithMessage(dir).that(load(dir).keys).containsExactlyElementsIn(english.keys)
        }
    }

    @Test
    fun `format arguments match across languages`() {
        val english = load("values")
        locales.forEach { dir ->
            val translated = load(dir)
            english.forEach { (key, text) ->
                assertWithMessage("$dir $key").that(formatArgs(translated.getValue(key))).isEqualTo(formatArgs(text))
            }
        }
    }
}
