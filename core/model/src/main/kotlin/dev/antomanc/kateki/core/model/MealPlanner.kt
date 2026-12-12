package dev.antomanc.kateki.core.model

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a planned meal should add up to. */
sealed interface MealPlanTarget {
    /** No number to hit: the planner follows the person's words, with the day's budget as context. */
    data object Free : MealPlanTarget

    /** Exactly what is left of today: the remaining kcal and the macros still missing. */
    data object RemainingToday : MealPlanTarget

    /**
     * Numbers the person chose. A macro left null follows the day's remaining (or the plan's)
     * proportions for [kcal]; the person's words still refine or override it.
     */
    data class Custom(
        val kcal: Int? = null,
        val protein: Int? = null,
        val carbs: Int? = null,
        val fat: Int? = null,
    ) : MealPlanTarget

    companion object {
        /** Closing the day once what is left fits in one meal (at most 45 % of the day's kcal); otherwise free. */
        fun defaultFor(summary: DaySummary): MealPlanTarget {
            val kcal = summary.targets.kcal
            val remaining = summary.remainingKcal
            return if (kcal > 0 && remaining > 0 && remaining <= kcal * CLOSING_SHARE) RemainingToday else Free
        }

        private const val CLOSING_SHARE = 0.45
    }
}

/** Energy and macros a meal aims at; null where nothing is asked. */
data class MealPlanNumbers(
    val kcal: Int? = null,
    val protein: Int? = null,
    val carbs: Int? = null,
    val fat: Int? = null,
) {
    val isEmpty: Boolean get() = kcal == null && protein == null && carbs == null && fat == null

    /** How far [totals] land from these numbers, in tolerances: at most 1 means within all of them. */
    fun drift(totals: RoundedNutrients): Double {
        val kcalDrift = kcal?.takeIf { it > 0 }?.let { abs(totals.kcal - it) / (it * KCAL_TOLERANCE) } ?: 0.0
        // A fit tests many portions per frame. Don't allocate a list and three pairs per candidate.
        val grams =
            maxOf(
                protein?.let { abs(totals.protein - it) } ?: 0,
                carbs?.let { abs(totals.carbs - it) } ?: 0,
                fat?.let { abs(totals.fat - it) } ?: 0,
            )
        return maxOf(kcalDrift, grams / MACRO_TOLERANCE_G)
    }

    fun isMetBy(totals: RoundedNutrients): Boolean = drift(totals) <= 1.0

    companion object {
        val NONE = MealPlanNumbers()

        /** A planned meal within 7 % of a kcal target is on it. */
        const val KCAL_TOLERANCE = 0.07

        /** A planned meal within 6 g of a macro target is on it. */
        const val MACRO_TOLERANCE_G = 6.0
    }
}

/**
 * A target turned into numbers for one day. [required] are the numbers the meal must land near
 * (the ones the person set, or what is left of today); [guide] adds the proportional macros a
 * custom kcal implies, which steer the plan without binding it.
 */
data class MealPlanAim(
    val required: MealPlanNumbers,
    val guide: MealPlanNumbers,
) {
    companion object {
        val FREE = MealPlanAim(MealPlanNumbers.NONE, MealPlanNumbers.NONE)
    }
}

/** The numbers this target asks of a meal eaten on the day [summary] describes. */
fun MealPlanTarget.aim(summary: DaySummary): MealPlanAim =
    when (this) {
        MealPlanTarget.Free -> {
            MealPlanAim.FREE
        }

        MealPlanTarget.RemainingToday -> {
            if (summary.remainingKcal <= 0) {
                MealPlanAim.FREE
            } else {
                val gap = MacroGap.of(summary)
                val numbers =
                    MealPlanNumbers(
                        kcal = gap.kcal,
                        protein = gap.protein.takeIf { it > 0 },
                        carbs = gap.carbs.takeIf { it > 0 },
                        fat = gap.fat.takeIf { it > 0 },
                    )
                MealPlanAim(numbers, numbers)
            }
        }

        is MealPlanTarget.Custom -> {
            val required = MealPlanNumbers(kcal, protein, carbs, fat)
            val positiveKcal = kcal?.takeIf { it > 0 }
            val share = positiveKcal?.let { proportions(summary) }
            MealPlanAim(
                required = required,
                guide =
                    required.copy(
                        protein = protein ?: share?.let { (it.protein * positiveKcal).roundToInt() },
                        carbs = carbs ?: share?.let { (it.carbs * positiveKcal).roundToInt() },
                        fat = fat ?: share?.let { (it.fat * positiveKcal).roundToInt() },
                    ),
            )
        }
    }

/**
 * Grams of each macro per kcal: what is left of today when every macro still misses something,
 * the day's plan otherwise; null without a plan to read them from.
 */
private fun proportions(summary: DaySummary): Nutrients? {
    val gap = MacroGap.of(summary)
    if (listOf(gap.kcal, gap.protein, gap.carbs, gap.fat).all { it > 0 }) {
        return Nutrients(1.0, gap.protein.toDouble(), gap.carbs.toDouble(), gap.fat.toDouble()) * (1.0 / gap.kcal)
    }
    val targets = summary.targets
    if (targets.kcal <= 0) return null
    return Nutrients(1.0, targets.protein.toDouble(), targets.carbs.toDouble(), targets.fat.toDouble()) * (1.0 / targets.kcal)
}

/** What is left of the day, per macro too; negative where the day is already over. */
val DaySummary.remaining: RoundedNutrients
    get() =
        RoundedNutrients(
            kcal = remainingKcal,
            protein = targets.protein - consumed.protein,
            carbs = targets.carbs - consumed.carbs,
            fat = targets.fat - consumed.fat,
        )

/**
 * The day once a meal with these [items] is logged: its rounded total joins the consumed sum, as a
 * logged meal would (SPEC §5.2), so the preview matches the hero after logging.
 */
fun DaySummary.after(items: List<MealItem>): DaySummary {
    val consumed = consumed + NutritionCalculator.mealTotals(items)
    return copy(consumed = consumed, remainingKcal = targets.kcal - consumed.kcal)
}

/**
 * A packaged product scanned for the planner, with its label values. It starts unpinned, so the
 * planner chooses how much of a 500 g pack or a litre carton goes in; [item] grams are its serving.
 */
data class PlannedBarcodeProduct(
    val barcode: String,
    val item: MealItem,
    val pinned: Boolean = false,
)

/** One grounded ingredient of a plan; a [pinned] one keeps its grams through every refinement. */
data class PlannedIngredient(
    val item: MealItem,
    val pinned: Boolean = false,
)

/** One request of the planning conversation, kept so later refinements remember it. */
data class MealPlanTurn(
    val instruction: String,
    val hadPhoto: Boolean = false,
    val assistantNote: String = "",
)

/** A planned meal: grounded items, totals computed in Kotlin, and the planner's short note. */
data class MealPlanProposal(
    val title: String,
    val items: List<PlannedIngredient>,
    val note: String,
) {
    val totals: RoundedNutrients get() = NutritionCalculator.mealTotals(asMealItems())

    fun asMealItems(): List<MealItem> = items.map { it.item }
}

/**
 * The day's planning session, kept across closing the sheet and restarts. It belongs to
 * [dateKey] (`YYYY-MM-DD`) and is dropped when the date rolls over, the meal is logged, or the
 * person starts over. [plannedTarget] is the target the [proposal] was planned for: when the
 * person picks another, the plan [isStale] until it is recalculated.
 */
data class MealPlanDraft(
    val dateKey: String,
    val target: MealPlanTarget,
    val scannedProducts: List<PlannedBarcodeProduct> = emptyList(),
    val excludedNames: List<String> = emptyList(),
    val history: List<MealPlanTurn> = emptyList(),
    val proposal: MealPlanProposal? = null,
    val plannedTarget: MealPlanTarget? = null,
) {
    /** The plan was made for another target than the one now chosen. */
    val isStale: Boolean get() = proposal != null && plannedTarget != null && plannedTarget != target
}

/** A meal already logged today, as the planner sees it. */
data class TodayMealSummary(
    val title: String,
    val totals: RoundedNutrients,
)

/** The active phase as the planner hears it: one line of context in its request (SPEC §5.4). */
enum class PhaseContext { CUT, DIET_BREAK, DYNAMIC_MAINTENANCE, LEAN_BULK, BULK }

/** What this phase means for a meal planned on [date]: a diet break inside a cut wins over the cut. */
fun Phase.plannerContext(date: LocalDate): PhaseContext =
    when {
        isOnDietBreak(date) -> PhaseContext.DIET_BREAK
        kind == PhaseKind.CUT -> PhaseContext.CUT
        kind == PhaseKind.MAINTAIN -> PhaseContext.DYNAMIC_MAINTENANCE
        strategy == PhaseStrategy.LEAN_BULK -> PhaseContext.LEAN_BULK
        else -> PhaseContext.BULK
    }

/**
 * One planning request. [photoUri] is context for this turn only (a fridge, a pack) and never
 * becomes the logged meal's photo. [phaseContext] is the active phase, if any.
 */
data class MealPlanRequest(
    val instruction: String,
    val target: MealPlanTarget,
    val summary: DaySummary,
    val diet: DietPreferences,
    val photoUri: String? = null,
    val todayMeals: List<TodayMealSummary> = emptyList(),
    val currentProposal: MealPlanProposal? = null,
    val scannedProducts: List<PlannedBarcodeProduct> = emptyList(),
    val excludedNames: List<String> = emptyList(),
    val history: List<MealPlanTurn> = emptyList(),
    val phaseContext: PhaseContext? = null,
)
