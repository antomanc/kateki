package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import kotlin.math.abs
import kotlin.math.max

/**
 * Sanity check on per-100 g values before an estimate is saved (SPEC §5.2).
 *
 * - An item whose macros add up to more than 102 g per 100 g is corrupt and rejected,
 *   whatever its source.
 * - An [NutritionSource.AI_ESTIMATE] item whose kcal strays more than 15 % from
 *   `4 P + 4 C + 9 F` gets its kcal normalized to that value: the model's numbers are a guess.
 * - An [NutritionSource.OFF] item is a printed label, and a label's energy legitimately differs
 *   from the general factors: fibre counts 2 kcal/g, alcohol 7, polyols and sweeteners such as
 *   erythritol less than sugar. Its kcal is kept when it fits between the energy protein and fat
 *   alone carry and the general factors plus fibre and alcohol, 15 % either way. A label outside
 *   that range is a data-entry slip: kilojoules typed as kilocalories are converted back,
 *   anything else becomes the general factors' energy (as for a drink whose alcohol the label
 *   does not state).
 * - Verified tables (CREA, USDA, curated) keep their own figures.
 */
object AtwaterValidator {
    const val MAX_MACRO_GRAMS = 102.0
    const val MAX_KCAL_DEVIATION = 0.15

    fun expectedKcal(
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Double = PROTEIN_KCAL * protein + CARBS_KCAL * carbs + FAT_KCAL * fat

    fun validate(items: List<MealItem>): AtwaterResult {
        val checked = items.map { it to checked(it.per100g, it.source, it.micronutrientsPer100g) }
        return AtwaterResult(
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
        val nonNegative = per100g.kcal >= 0 && per100g.protein >= 0 && per100g.carbs >= 0 && per100g.fat >= 0
        if (!per100g.kcal.isFinite() || !nonNegative || per100g.protein + per100g.carbs + per100g.fat > MAX_MACRO_GRAMS) return null
        val expected = expectedKcal(per100g.protein, per100g.carbs, per100g.fat)
        return when (source) {
            NutritionSource.AI_ESTIMATE -> {
                val deviation = abs(per100g.kcal - expected) / max(per100g.kcal, 1.0)
                if (deviation > MAX_KCAL_DEVIATION) per100g.copy(kcal = expected) else per100g
            }

            NutritionSource.OFF -> {
                per100g.copy(kcal = labelKcal(per100g, expected, micronutrients))
            }

            else -> {
                per100g
            }
        }
    }

    /** A label's energy, kept when its macros, fibre and alcohol can explain it. */
    private fun labelKcal(
        per100g: Nutrients,
        expected: Double,
        micronutrients: Micronutrients,
    ): Double {
        // 100 g hold at most 100 g: a fibre or alcohol figure beyond what the macros leave is a slip, not energy.
        val room = max(HUNDRED_GRAMS - per100g.protein - per100g.carbs - per100g.fat, 0.0)
        val fibre = (micronutrients[Nutrient.FIBER] ?: 0.0).coerceIn(0.0, room)
        val alcohol = (micronutrients[Nutrient.ALCOHOL] ?: 0.0).coerceIn(0.0, room - fibre)
        // Carbs may be polyols or sweeteners worth almost nothing: protein and fat set the floor.
        val low = (PROTEIN_KCAL * per100g.protein + FAT_KCAL * per100g.fat) * (1 - MAX_KCAL_DEVIATION)
        val withExtras = expected + FIBRE_KCAL * fibre + ALCOHOL_KCAL * alcohol
        val high = max(withExtras * (1 + MAX_KCAL_DEVIATION), low)
        val kcal = per100g.kcal
        val fromKilojoules = kcal / KJ_PER_KCAL
        // Kilojoules typed as kilocalories land 4.184 times too high. Only a close fit counts as that slip, and
        // the converted value must itself be one this check keeps, so checking a label twice changes nothing.
        // A declared fibre or alcohol contribution may be substantial. A clipped or corrupt
        // micronutrient must not turn a nonsense number into an apparently valid kJ reading.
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

/** Items that passed, kcal normalized where needed, and items rejected as corrupt. */
data class AtwaterResult(
    val items: List<MealItem>,
    val rejected: List<MealItem>,
)
