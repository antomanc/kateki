package dev.antomanc.kateki.core.ai.fake

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealPlannerEngine
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.aim
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A planner with no network, for tests and previews. It keeps the current plan (or starts from
 * the scanned products and a plate the diet allows), drops what the person excluded, and scales
 * the unpinned items to the target's kcal in round grams; pinned items never move.
 */
class FakeMealPlannerEngine(
    private val language: Language,
    private val ids: IdSource,
    private val latency: Duration = 900.milliseconds,
) : MealPlannerEngine {
    override suspend fun plan(request: MealPlanRequest): MealPlanProposal {
        delay(latency)
        val excluded = request.excludedNames.map { it.trim().lowercase() }.toSet()
        val start =
            request.currentProposal?.items
                ?: (request.scannedProducts.map { PlannedIngredient(it.item, it.pinned) } + plate(request.diet.profile))
        val kept =
            start.filter {
                it.item.name
                    .trim()
                    .lowercase() !in excluded
            }
        val aimKcal =
            request.target
                .aim(request.summary)
                .guide.kcal ?: freeKcal(request)
        val items = scaled(kept, aimKcal)
        val italian = language == Language.IT
        val title = request.currentProposal?.title ?: if (italian) "Piatto pianificato" else "Planned plate"
        val note =
            when {
                kept.size < start.size && italian -> "Ho tolto ciò che hai escluso e ridosato il resto su circa $aimKcal kcal."
                kept.size < start.size -> "Left out what you removed and dosed the rest to about $aimKcal kcal."
                italian -> "Dosato su circa $aimKcal kcal, tenendo fermi gli ingredienti bloccati."
                else -> "Dosed to about $aimKcal kcal, keeping pinned ingredients as they are."
            }
        return MealPlanProposal(title = title, items = items, note = note)
    }

    /** A plate the diet allows: a starch, a protein food, a vegetable and the oil to cook it. */
    private fun plate(diet: DietaryProfile): List<PlannedIngredient> {
        val protein = if (diet == DietaryProfile.VEGAN) "tofu" to 150.0 else "greek_yogurt" to 170.0
        return listOf("rice" to 180.0, protein, "zucchini" to 150.0, "olive_oil" to 10.0)
            .map { (key, grams) -> PlannedIngredient(FakeFoods.item(key, grams, ids, language)) }
    }

    /** Without a number to hit, what is left of the day within one sensible meal. */
    private fun freeKcal(request: MealPlanRequest): Int = request.summary.remainingKcal.coerceIn(MIN_MEAL_KCAL, MAX_MEAL_KCAL)

    private fun scaled(
        items: List<PlannedIngredient>,
        kcal: Int,
    ): List<PlannedIngredient> {
        val pinned = NutritionCalculator.exactTotals(items.filter { it.pinned }.map { it.item }).kcal
        val free = NutritionCalculator.exactTotals(items.filterNot { it.pinned }.map { it.item }).kcal
        if (free <= 0.0) return items
        val factor = ((kcal - pinned) / free).coerceIn(MIN_FACTOR, MAX_FACTOR)
        return items.map { planned ->
            if (planned.pinned) {
                planned
            } else {
                val step = if (planned.item.isAddedFat) FAT_STEP else STEP
                val grams = ((planned.item.grams * factor / step).roundToInt() * step).coerceAtLeast(step)
                planned.copy(item = planned.item.copy(grams = grams))
            }
        }
    }

    private companion object {
        const val MIN_MEAL_KCAL = 350
        const val MAX_MEAL_KCAL = 900
        const val MIN_FACTOR = 0.3
        const val MAX_FACTOR = 3.0
        const val STEP = 10.0
        const val FAT_STEP = 5.0
    }
}
