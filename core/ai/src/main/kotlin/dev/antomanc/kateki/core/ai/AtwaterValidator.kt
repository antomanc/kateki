package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import kotlin.math.abs
import kotlin.math.max

/**
 * Sanity check on per-100 g values before an estimate is saved (SPEC §5.2).
 *
 * - An item whose macros add up to more than 102 g per 100 g is corrupt and rejected,
 *   whatever its source.
 * - An [NutritionSource.AI_ESTIMATE] or [NutritionSource.OFF] item whose kcal strays more than
 *   15 % from `4 P + 4 C + 9 F` gets its kcal normalized to that value. Verified tables
 *   (CREA, USDA, curated) keep their own figures: alcohol, polyols and fibre make them
 *   legitimately differ from the general factors.
 */
object AtwaterValidator {
    const val MAX_MACRO_GRAMS = 102.0
    const val MAX_KCAL_DEVIATION = 0.15

    private val normalized = setOf(NutritionSource.AI_ESTIMATE, NutritionSource.OFF)

    fun expectedKcal(
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Double = PROTEIN_KCAL * protein + CARBS_KCAL * carbs + FAT_KCAL * fat

    fun validate(items: List<MealItem>): AtwaterResult {
        val checked = items.map { it to checked(it.per100g, it.source) }
        return AtwaterResult(
            items = checked.mapNotNull { (item, values) -> values?.let { item.copy(per100g = it) } },
            rejected = checked.filter { it.second == null }.map { it.first },
        )
    }

    /** [per100g] as it may be saved for [source] (kcal normalized where needed), or null when it is corrupt. */
    fun checked(
        per100g: Nutrients,
        source: NutritionSource,
    ): Nutrients? {
        val nonNegative = per100g.kcal >= 0 && per100g.protein >= 0 && per100g.carbs >= 0 && per100g.fat >= 0
        if (!nonNegative || per100g.protein + per100g.carbs + per100g.fat > MAX_MACRO_GRAMS) return null
        if (source !in normalized) return per100g
        val expected = expectedKcal(per100g.protein, per100g.carbs, per100g.fat)
        val deviation = abs(per100g.kcal - expected) / max(per100g.kcal, 1.0)
        return if (deviation > MAX_KCAL_DEVIATION) per100g.copy(kcal = expected) else per100g
    }

    private const val PROTEIN_KCAL = 4.0
    private const val CARBS_KCAL = 4.0
    private const val FAT_KCAL = 9.0
}

/** Items that passed, kcal normalized where needed, and items rejected as corrupt. */
data class AtwaterResult(
    val items: List<MealItem>,
    val rejected: List<MealItem>,
)
