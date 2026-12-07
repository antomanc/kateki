package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.NutritionCalculator
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PROTEIN_HINT_GRAMS = 3
private const val MINUS = '−'

/**
 * The small delta shown next to a clarification answer: protein when it moves by 3 g or more
 * ("−5P"), otherwise kcal ("+90"). The current answer gets none.
 */
fun clarificationHint(
    current: ClarificationOption,
    option: ClarificationOption,
    proteinLetter: String,
): String? {
    if (option.isCurrent) return null
    val base = NutritionCalculator.exactTotals(current.items)
    val other = NutritionCalculator.exactTotals(option.items)
    val protein = (other.protein - base.protein).roundToInt()
    val kcal = (other.kcal - base.kcal).roundToInt()
    return when {
        abs(protein) >= PROTEIN_HINT_GRAMS -> signed(protein) + proteinLetter
        kcal != 0 -> signed(kcal)
        else -> null
    }
}

private fun signed(value: Int) = (if (value < 0) MINUS else '+') + abs(value).toString()
