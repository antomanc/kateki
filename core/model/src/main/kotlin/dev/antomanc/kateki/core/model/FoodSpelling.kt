package dev.antomanc.kateki.core.model

import kotlin.math.abs

const val MIN_FOOD_TYPO_LENGTH = 6

/** One insertion, deletion, substitution or adjacent swap on a long word. Never guess product numbers. */
fun isFoodTypo(a: String, b: String): Boolean {
    if (minOf(a.length, b.length) < MIN_FOOD_TYPO_LENGTH || abs(a.length - b.length) > 1) return false
    if (!a.all(Char::isLetter) || !b.all(Char::isLetter)) return false
    var i = 0
    while (i < minOf(a.length, b.length) && a[i] == b[i]) i++
    if (i == a.length) return a.length != b.length
    if (a.length != b.length) {
        val (short, long) = if (a.length < b.length) a to b else b to a
        return short.regionMatches(i, long, i + 1, short.length - i)
    }
    return a.regionMatches(i + 1, b, i + 1, a.length - i - 1) ||
        (
            i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] &&
                a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
        )
}
