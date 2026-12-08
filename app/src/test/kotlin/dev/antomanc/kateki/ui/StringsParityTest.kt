package dev.antomanc.kateki.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every translatable key exists in English and in every translation, with the same format
 * arguments; a plural form by form, a quantity English lacks against English `other`. The same
 * checks as `scripts/check_strings.py`.
 */
class StringsParityTest {
    private val res = File("src/main/res")

    /** `tag/name` to its texts: a string's under "", a plural's by quantity. */
    private fun load(dir: String): Map<String, Map<String, String>> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml"))
        val nodes = document.documentElement.childNodes
        return (0 until nodes.length)
            .mapNotNull { nodes.item(it) as? Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { element ->
                val key = "${element.tagName}/${element.getAttribute("name")}"
                val texts =
                    if (element.tagName == "plurals") {
                        val items = element.getElementsByTagName("item")
                        (0 until items.length).associate { index ->
                            val item = items.item(index) as Element
                            item.getAttribute("quantity") to item.textContent
                        }
                    } else {
                        mapOf("" to element.textContent)
                    }
                key to texts
            }
    }

    private fun formatArgs(text: String) =
        FORMAT_ARG
            .findAll(text)
            .map { it.value }
            .filterNot { it == "%%" || it == "%n" }
            .distinct()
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
    fun `format arguments match across languages, plural form by plural form`() {
        val english = load("values")
        locales.forEach { dir ->
            val translated = load(dir)
            english.forEach { (key, forms) ->
                translated.getValue(key).forEach { (quantity, text) ->
                    val reference = forms[quantity] ?: forms.getValue("other")
                    assertWithMessage("$dir $key $quantity").that(formatArgs(text)).isEqualTo(formatArgs(reference))
                }
            }
        }
    }

    @Test
    fun `every formatter conversion is an argument, and a percent in prose is not`() {
        assertThat(formatArgs("%1\$s and %2\$d, %.1f kg, %,d steps, 100%%")).containsExactly("%,d", "%.1f", "%1\$s", "%2\$d")
        assertThat(formatArgs("at least 70% of the energy, 0.5 % a week")).isEmpty()
    }

    private companion object {
        /** java.util.Formatter's `%[index$][flags][width][.precision]conversion`, without the space flag prose trips. */
        val FORMAT_ARG = Regex("""%(?:\d+\$)?[-#+0,(<]*\d*(?:\.\d+)?(?:[tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaAn%])""")
    }
}
