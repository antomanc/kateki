package dev.antomanc.kateki.core.nutrition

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
            "a",
            "an",
            "without",
        )

    /** Common culinary shorthands and irregular plurals in Italian and English. */
    private val SYNONYMS: Map<String, List<String>> =
        mapOf(
            "evo" to listOf("extravergine", "oliva"),
            "albumi" to listOf("albume"),
            "uova" to listOf("uovo"),
            "uovo" to listOf("uova"),
            "fiocchi" to listOf("avena"),
            "soia" to listOf("soia"),
            "soya" to listOf("soy"),
            "soymilk" to listOf("soy", "milk"),
            "oatmilk" to listOf("oat", "milk"),
            "chickpeas" to listOf("chickpea"),
            "lentils" to listOf("lentil"),
            "almonds" to listOf("almond"),
            "walnuts" to listOf("walnut"),
            "bananas" to listOf("banana"),
            "apples" to listOf("apple"),
            "eggs" to listOf("egg"),
            "oats" to listOf("oat"),
            "tomatoes" to listOf("tomato"),
            "potatoes" to listOf("potato"),
            "berries" to listOf("berry"),
            "strawberries" to listOf("strawberry"),
            "blueberries" to listOf("blueberry"),
            "beans" to listOf("bean"),
            "carrots" to listOf("carrot"),
            "peanuts" to listOf("peanut"),
            "mele" to listOf("mela"),
            "banane" to listOf("banana"),
            "mandorle" to listOf("mandorla"),
            "noci" to listOf("noce"),
            "pomodori" to listOf("pomodoro"),
            "patate" to listOf("patata"),
            "carote" to listOf("carota"),
            "zucchine" to listOf("zucchina"),
            "fagioli" to listOf("fagioli"),
        )

    /** Phrase-level rewrites for Italian/English everyday expressions. */
    private val PHRASE_REWRITES: List<Pair<List<String>, List<String>>> =
        listOf(
            listOf("olio", "evo") to listOf("olio", "extravergine"),
            listOf("latte", "soia") to listOf("bevanda", "soia"),
            listOf("latte", "avena") to listOf("bevanda", "avena"),
            listOf("latte", "mandorla") to listOf("bevanda", "mandorla"),
            listOf("latte", "mandorle") to listOf("bevanda", "mandorla"),
            listOf("fiocchi", "avena") to listOf("avena"),
        )

    /** State, cooking and generic modifiers dropped before falling back to an OR query. */
    private val RELAXABLE_MODIFIERS =
        setOf(
            "raw",
            "cooked",
            "boiled",
            "roasted",
            "baked",
            "grilled",
            "fried",
            "steamed",
            "braised",
            "sauteed",
            "stewed",
            "poached",
            "fresh",
            "dry",
            "dried",
            "whole",
            "plain",
            "regular",
            "mixed",
            "unsweetened",
            "sweetened",
            "reduced",
            "lowfat",
            "fatfree",
            "soft",
            "drink",
            "crudo",
            "cruda",
            "crudi",
            "crude",
            "cotto",
            "cotta",
            "cotti",
            "cotte",
            "secco",
            "secca",
            "secchi",
            "secche",
            "lessato",
            "lessati",
            "arrostito",
            "fresco",
            "fresca",
        )

    fun isStopWord(word: String): Boolean = word in STOP_WORDS

    fun isRelaxableModifier(word: String): Boolean = word in RELAXABLE_MODIFIERS

    fun terms(text: String): List<String> =
        WORD
            .findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= MIN_LENGTH && it !in STOP_WORDS }
            .distinct()
            .toList()

    /**
     * Rewrites culinary shorthands and plural forms into canonical search terms.
     * Returned only as a secondary query when the raw terms produce no matches.
     */
    fun expand(terms: List<String>): List<String> {
        if (terms.isEmpty()) return emptyList()
        for ((from, to) in PHRASE_REWRITES) {
            if (terms.containsAll(from)) {
                val remainder = terms.filterNot { it in from }
                return (to + remainder).distinct()
            }
        }
        return terms
            .flatMap { term -> SYNONYMS[term] ?: listOf(singularize(term)) }
            .distinct()
    }

    private const val MIN_PLURAL_IES_LEN = 4
    private const val MIN_PLURAL_S_LEN = 3
    private const val SUFFIX_IES_LEN = 3

    private fun singularize(term: String): String =
        when {
            term.length > MIN_PLURAL_IES_LEN && term.endsWith("ies") -> {
                term.dropLast(SUFFIX_IES_LEN) + "y"
            }

            term.length > MIN_PLURAL_IES_LEN && term.endsWith("es") &&
                (term.endsWith("oes") || term.endsWith("ches") || term.endsWith("shes")) -> {
                term.dropLast(2)
            }

            term.length > MIN_PLURAL_S_LEN && term.endsWith("s") && !term.endsWith("ss") && !term.endsWith("us") -> {
                term.dropLast(1)
            }

            else -> {
                term
            }
        }

    /** Every term must match: the precise expression, tried first. */
    fun all(terms: List<String>): String = terms.joinToString(" AND ") { "\"$it\"*" }

    /** Any term may match: the fallback when the precise expression finds nothing. */
    fun any(terms: List<String>): String = terms.joinToString(" OR ") { "\"$it\"*" }
}
