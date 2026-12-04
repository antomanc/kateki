package dev.antomanc.kateki.core.data.nutrition

/**
 * Turns free text into FTS5 match expressions. Every word becomes a quoted prefix term, so
 * user text can never inject FTS syntax and "ceci" also finds "ceci lessati". Filler words
 * ("di", "with", ...) are dropped; diacritics are left to the `unicode61 remove_diacritics`
 * tokenizer on both sides.
 */
internal object FtsQuery {
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private const val MIN_LENGTH = 2

    private val STOP_WORDS =
        setOf(
            "di",
            "da",
            "del",
            "della",
            "dello",
            "dei",
            "degli",
            "delle",
            "con",
            "al",
            "alla",
            "allo",
            "ai",
            "agli",
            "alle",
            "il",
            "lo",
            "la",
            "le",
            "gli",
            "un",
            "una",
            "uno",
            "in",
            "e",
            "ed",
            "per",
            "su",
            "senza",
            "the",
            "of",
            "with",
            "and",
            "or",
            "in",
            "a",
            "an",
            "without",
        )

    fun terms(text: String): List<String> =
        WORD
            .findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= MIN_LENGTH && it !in STOP_WORDS }
            .distinct()
            .toList()

    /** Every term must match: the precise expression, tried first. */
    fun all(terms: List<String>): String = terms.joinToString(" AND ") { "\"$it\"*" }

    /** Any term may match: the fallback when the precise expression finds nothing. */
    fun any(terms: List<String>): String = terms.joinToString(" OR ") { "\"$it\"*" }
}
