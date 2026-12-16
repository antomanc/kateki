package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.isFoodTypo
import java.text.Normalizer

private val marks = Regex("""\p{M}+""")
private val word = Regex("""[\p{L}\p{N}]+""")
private val connectors = setOf("d", "l", "di", "da", "con", "al", "alla", "alle", "agli", "allo", "ai", "del", "della", "of", "with")

private fun words(name: String): List<String> {
    val folded = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(marks, "")
    return word
        .findAll(folded)
        .map { it.value }
        .filterNot { it in connectors }
        .toList()
}

/** Stable buckets preserve recency within each tier. No edit matrix or sorting on each keystroke. */
internal class FoodNameIndex<T>(items: List<T>, name: (T) -> String) {
    private val entries = items.map { it to words(name(it)) }

    private enum class Match { EXACT, WORDS, PREFIX, TYPO }

    fun search(query: String, limit: Int): List<T> {
        val terms = words(query)
        if (terms.none { it.length >= 2 }) return emptyList()
        val buckets = Match.entries.associateWith { mutableListOf<T>() }
        for ((item, tokens) in entries) {
            val match = rank(terms, tokens) ?: continue
            val bucket = buckets.getValue(match)
            if (bucket.size < limit) bucket.add(item)
        }
        return buckets.values.flatten().take(limit)
    }

    private fun rank(terms: List<String>, tokens: List<String>): Match? {
        if (terms == tokens) return Match.EXACT
        var tier = Match.WORDS
        for (term in terms) {
            when {
                term in tokens -> continue
                tokens.any { it.startsWith(term) } -> tier = maxOf(tier, Match.PREFIX)
                tier != Match.TYPO && tokens.any { isFoodTypo(term, it) } -> tier = Match.TYPO
                else -> return null
            }
        }
        return tier
    }
}
