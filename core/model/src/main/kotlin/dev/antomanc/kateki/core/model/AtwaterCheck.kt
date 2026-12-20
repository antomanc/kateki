package dev.antomanc.kateki.core.model

import kotlin.math.abs
import kotlin.math.max

/**
 * Pure domain sanity check on per-100 g nutrition values before saving (SPEC §5.2).
 *
 * Shared across `:core:ai`, `:core:sync`, `:core:data`, and `:mcp` so every write path applies
 * identical Atwater rules without pulling AI clients into data or sync layers.
 */
object AtwaterCheck {
    const val MAX_MACRO_GRAMS = 102.0
    const val MAX_KCAL_DEVIATION = 0.15

    fun expectedKcal(
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Double = PROTEIN_KCAL * protein + CARBS_KCAL * carbs + FAT_KCAL * fat

    fun validate(items: List<MealItem>): AtwaterCheckResult {
        val checked = items.map { it to checked(it.per100g, it.source, it.micronutrientsPer100g) }
        return AtwaterCheckResult(
            items = checked.mapNotNull { (item, values) -> values?.let { item.copy(per100g = it) } },
            rejected = checked.filter { it.second == null }.map { it.first },
        )
    }

    /**
     * [per100g] as it may be saved for [source] (kcal normalized where needed), or null when it
     * is corrupt. [micronutrients] tells a label's fibre and alcohol, when it prints them.
     */
    fun checked(
        per100g: Nutrients,
        source: NutritionSource,
        micronutrients: Micronutrients = Micronutrients.UNKNOWN,
    ): Nutrients? {
        val finite =
            per100g.kcal.isFinite() &&
                per100g.protein.isFinite() &&
                per100g.carbs.isFinite() &&
                per100g.fat.isFinite()
        val nonNegative = per100g.kcal >= 0 && per100g.protein >= 0 && per100g.carbs >= 0 && per100g.fat >= 0
        if (!finite || !nonNegative || per100g.protein + per100g.carbs + per100g.fat > MAX_MACRO_GRAMS) return null
        val expected = expectedKcal(per100g.protein, per100g.carbs, per100g.fat)
        return when (source) {
            NutritionSource.AI_ESTIMATE -> {
                val deviation = abs(per100g.kcal - expected) / max(per100g.kcal, 1.0)
                if (deviation > MAX_KCAL_DEVIATION) per100g.copy(kcal = expected) else per100g
            }

            NutritionSource.OFF, NutritionSource.USER_LABEL -> {
                per100g.copy(kcal = labelKcal(per100g, expected, micronutrients))
            }

            else -> {
                per100g
            }
        }
    }

    private fun labelKcal(
        per100g: Nutrients,
        expected: Double,
        micronutrients: Micronutrients,
    ): Double {
        val room = max(HUNDRED_GRAMS - per100g.protein - per100g.carbs - per100g.fat, 0.0)
        val fibre = (micronutrients[Nutrient.FIBER] ?: 0.0).coerceIn(0.0, room)
        val alcohol = (micronutrients[Nutrient.ALCOHOL] ?: 0.0).coerceIn(0.0, room - fibre)
        val low = (PROTEIN_KCAL * per100g.protein + FAT_KCAL * per100g.fat) * (1 - MAX_KCAL_DEVIATION)
        val withExtras = expected + FIBRE_KCAL * fibre + ALCOHOL_KCAL * alcohol
        val high = max(withExtras * (1 + MAX_KCAL_DEVIATION), low)
        val kcal = per100g.kcal
        val fromKilojoules = kcal / KJ_PER_KCAL
        val extrasValid = (micronutrients[Nutrient.FIBER] ?: 0.0) == fibre && (micronutrients[Nutrient.ALCOHOL] ?: 0.0) == alcohol
        val tolerance = MAX_KCAL_DEVIATION * max(fromKilojoules, 1.0)
        val kilojouleSlip =
            kcal > high &&
                fromKilojoules in low..high &&
                (abs(fromKilojoules - expected) <= tolerance || (extrasValid && abs(fromKilojoules - withExtras) <= tolerance))
        return when {
            kcal in low..high -> kcal
            kilojouleSlip -> fromKilojoules
            else -> expected
        }
    }

    private const val PROTEIN_KCAL = 4.0
    private const val CARBS_KCAL = 4.0
    private const val FAT_KCAL = 9.0
    private const val FIBRE_KCAL = 2.0
    private const val ALCOHOL_KCAL = 7.0
    private const val KJ_PER_KCAL = 4.184
    private const val HUNDRED_GRAMS = 100.0
}

/** Items that passed Atwater validation (normalized where needed) and items rejected as corrupt. */
data class AtwaterCheckResult(
    val items: List<MealItem>,
    val rejected: List<MealItem>,
)
