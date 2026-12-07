package dev.antomanc.kateki.core.model

import java.time.LocalTime

/** Whether grams refer to the food raw, cooked, or as served (dishes, drinks, spreads). */
enum class WeightState { RAW, COOKED, AS_SERVED }

/** Where an item's per-100 g values come from. */
enum class NutritionSource { PRESET, CREA, USDA, CURATED, OFF, AI_ESTIMATE }

/**
 * One ingredient of a meal. Its contribution is always `grams / 100 * per100g`, and the same for
 * [micronutrientsPer100g], whose missing nutrients are unknown.
 */
data class MealItem(
    val id: Long,
    val foodKey: String,
    val name: String,
    val grams: Double,
    val per100g: Nutrients,
    val weightState: WeightState,
    val source: NutritionSource,
    val isAddedFat: Boolean = false,
    val micronutrientsPer100g: Micronutrients = Micronutrients.UNKNOWN,
) {
    val nutrients: Nutrients get() = per100g * (grams / 100.0)

    val micronutrients: Micronutrients get() = micronutrientsPer100g * (grams / 100.0)
}

/**
 * [PENDING]: being estimated. [QUEUED]: waiting for the network (or the user's own server),
 * estimated on its own when it is back. [ERROR]: failed for another reason; tap retries.
 */
enum class MealStatus { PENDING, QUEUED, READY, ERROR }

/** What the user typed, dictated or photographed. */
data class MealInput(
    val text: String,
    val photoUri: String? = null,
    val audioUri: String? = null,
)

/**
 * A one-tap question attached to a meal. Each option carries the full item list the meal
 * would have if chosen, so answering costs zero tokens and zero latency.
 */
data class Clarification(
    val question: String,
    val options: List<ClarificationOption>,
)

data class ClarificationOption(
    val label: String,
    val isCurrent: Boolean,
    val items: List<MealItem>,
)

data class Meal(
    val id: Long,
    val time: LocalTime,
    val title: String,
    val items: List<MealItem>,
    val status: MealStatus,
    val photo: String? = null,
    val clarification: Clarification? = null,
    val input: MealInput? = null,
    val errorMessage: String? = null,
) {
    /** The rounded totals the list shows for this meal. */
    val totals: RoundedNutrients get() = NutritionCalculator.mealTotals(items)

    val totalKcalRounded: Int get() = totals.kcal
}

/** What an engine returns for an input: a title, grounded items, and at most one clarification. */
data class MealEstimate(
    val title: String,
    val items: List<MealItem>,
    val clarification: Clarification? = null,
    val photo: String? = null,
)

/** A saved meal the user re-logs with one tap. */
data class Preset(
    val id: Long,
    val name: String,
    val items: List<MealItem>,
    val photo: String? = null,
) {
    val totals: RoundedNutrients get() = NutritionCalculator.mealTotals(items)
}
