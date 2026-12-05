package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.WeightState
import java.text.Normalizer

internal data class ParsedSegment(
    val grams: Double,
    val foodQuery: String,
    val weightStateHint: WeightState?,
)

/**
 * Splits explicit-quantity meal strings (e.g. `"100g pasta cruda, 10g olio evo"`, `"2 uova"`)
 * into deterministic [ParsedSegment]s, returning `null` whenever anything looks vague or composite.
 */
internal object LocalSegmentParser {
    private const val MAX_SEGMENTS = 6
    private const val MAX_COUNT = 20
    private const val MAX_GRAMS = 5_000.0
    private const val GRAMS_PER_KG = 1_000.0
    private const val GRAMS_PER_TBSP = 10.0
    private const val GRAMS_PER_TSP = 5.0
    private const val EGG_GRAMS = 55.0
    private const val BANANA_GRAMS = 120.0
    private const val APPLE_GRAMS = 180.0
    private const val GROUP_THREE = 3

    private val SEGMENT_SPLIT = Regex("""\s*(?:,|;|\+|\n|\be\b|\bed\b|\band\b)\s*""", RegexOption.IGNORE_CASE)
    private val LEADING_QTY =
        Regex(
            """^(\d+(?:[.,]\d+)?)\s*(g|gr|grammi|grams|ml|kg|cucchiai[o]?|tbsp|cucchiain[oi]?|tsp)\b\s*(.+)$""",
            RegexOption.IGNORE_CASE,
        )
    private val TRAILING_QTY =
        Regex(
            """^(.+?)\s+(\d+(?:[.,]\d+)?)\s*(g|gr|grammi|grams|ml|kg)$""",
            RegexOption.IGNORE_CASE,
        )
    private val COUNTED_FOOD =
        Regex(
            """^(\d+)\s+(uov[oa]|eggs?|banan[ae]s?|mel[ae]|apples?)\b(.*)$""",
            RegexOption.IGNORE_CASE,
        )
    private val COUNTED_UNITS: Map<String, Pair<Double, String>> =
        mapOf(
            "uovo" to (EGG_GRAMS to "uovo"),
            "uova" to (EGG_GRAMS to "uovo"),
            "egg" to (EGG_GRAMS to "egg"),
            "eggs" to (EGG_GRAMS to "egg"),
            "banana" to (BANANA_GRAMS to "banana"),
            "banane" to (BANANA_GRAMS to "banana"),
            "bananas" to (BANANA_GRAMS to "banana"),
            "mela" to (APPLE_GRAMS to "mela"),
            "mele" to (APPLE_GRAMS to "mela"),
            "apple" to (APPLE_GRAMS to "apple"),
            "apples" to (APPLE_GRAMS to "apple"),
        )
    private val VAGUE_PATTERN =
        Regex(
            """\b(circa|piatto|porzione|abbondante|scarso|ristorante|trattoria|homemade|""" +
                """fatto in casa|al forno|alla|with|about|around|bowl|plate|serving|con)\b""",
            RegexOption.IGNORE_CASE,
        )
    private val RAW_WORDS = Regex("""\b(crud[oaie]|secc[oahe]|raw|dry|uncooked)\b""", RegexOption.IGNORE_CASE)
    private val COOKED_WORDS = Regex("""\b(cott[oaie]|lessat[oaie]|bollit[oaie]|cooked|boiled)\b""", RegexOption.IGNORE_CASE)
    private val STATE_STRIP =
        Regex(
            """\b(crud[oaie]|secc[oahe]|raw|dry|uncooked|cott[oaie]|lessat[oaie]|bollit[oaie]|cooked|boiled)\b""",
            RegexOption.IGNORE_CASE,
        )
    private val ADDED_FAT_PATTERN = Regex("""\b(olio|oil|burro|butter|strutto|lard|ghee|margarina|margarine)\b""", RegexOption.IGNORE_CASE)
    private val DIACRITICS = Regex("""\p{InCombiningDiacriticalMarks}+""")
    private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val MULTI_SPACE = Regex("""\s+""")

    fun parseAll(raw: String): List<ParsedSegment>? {
        val text = raw.trim()
        if (text.isEmpty() || VAGUE_PATTERN.containsMatchIn(text)) return null
        val parts = text.split(SEGMENT_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.size > MAX_SEGMENTS) return null
        val parsed = parts.mapNotNull(::parseOne)
        return parsed.takeIf { it.size == parts.size }
    }

    fun parseOne(segment: String): ParsedSegment? = parseLeading(segment) ?: parseTrailing(segment) ?: parseCounted(segment)

    fun isAddedFatName(name: String): Boolean = ADDED_FAT_PATTERN.containsMatchIn(name)

    fun normalize(text: String): String =
        Normalizer
            .normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .replace(NON_WORD, " ")
            .replace(MULTI_SPACE, " ")
            .trim()

    fun words(normalized: String): List<String> = normalized.split(' ').filter { it.length >= 2 }

    private fun parseLeading(segment: String): ParsedSegment? {
        val match = LEADING_QTY.matchEntire(segment) ?: return null
        val grams = parseGrams(match.groupValues[1], match.groupValues[2]) ?: return null
        return buildSegment(grams, match.groupValues[GROUP_THREE])
    }

    private fun parseTrailing(segment: String): ParsedSegment? {
        val match = TRAILING_QTY.matchEntire(segment) ?: return null
        val grams = parseGrams(match.groupValues[2], match.groupValues[GROUP_THREE]) ?: return null
        return buildSegment(grams, match.groupValues[1])
    }

    private fun parseCounted(segment: String): ParsedSegment? {
        val match = COUNTED_FOOD.matchEntire(segment) ?: return null
        val count = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..MAX_COUNT } ?: return null
        val (unitGrams, canonical) = COUNTED_UNITS[match.groupValues[2].lowercase()] ?: return null
        val extra = match.groupValues[GROUP_THREE].trim()
        val query = if (extra.isBlank()) canonical else "$canonical $extra"
        return buildSegment(count * unitGrams, query)
    }

    private fun buildSegment(
        grams: Double,
        rawFood: String,
    ): ParsedSegment? {
        if (grams <= 0.0 || grams > MAX_GRAMS) return null
        val cleaned =
            rawFood
                .trim()
                .removePrefix("di ")
                .removePrefix("d'")
                .removePrefix("of ")
                .trim()
        val hint =
            when {
                RAW_WORDS.containsMatchIn(cleaned) -> WeightState.RAW
                COOKED_WORDS.containsMatchIn(cleaned) -> WeightState.COOKED
                else -> null
            }
        val query = cleaned.replace(STATE_STRIP, " ").replace(MULTI_SPACE, " ").trim()
        return if (cleaned.length >= 2 && query.length >= 2) ParsedSegment(grams, query, hint) else null
    }

    private fun parseGrams(
        rawNumber: String,
        rawUnit: String,
    ): Double? {
        val value = rawNumber.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
        return when (rawUnit.lowercase()) {
            "g", "gr", "grammi", "grams", "ml" -> value
            "kg" -> value * GRAMS_PER_KG
            "cucchiaio", "cucchiai", "tbsp" -> value * GRAMS_PER_TBSP
            "cucchiaino", "cucchiaini", "tsp" -> value * GRAMS_PER_TSP
            else -> null
        }
    }
}
