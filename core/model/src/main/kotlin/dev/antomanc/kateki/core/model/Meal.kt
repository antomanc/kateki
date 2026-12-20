package dev.antomanc.kateki.core.model

import java.time.LocalTime

/** Whether grams refer to the food raw, cooked, or as served (dishes, drinks, spreads). */
enum class WeightState { RAW, COOKED, AS_SERVED }

/** Where an item's per-100 g values come from. */
enum class NutritionSource { PRESET, CREA, USDA, CURATED, OFF, AI_ESTIMATE, USER_LABEL }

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
    val icon: String? = null,
) {
    val nutrients: Nutrients get() = per100g.forGrams(grams)

    val micronutrients: Micronutrients get() = micronutrientsPer100g * (grams / 100.0)
}

/**
 * [PENDING]: being estimated. [QUEUED]: waiting for the network (or the user's own server),
 * estimated on its own when it is back. [ERROR]: failed for another reason; tap retries.
 * A summary of [MealState] for filters and queries; the state itself lives in [Meal.state].
 */
enum class MealStatus { PENDING, QUEUED, READY, ERROR, REVIEW }

/** Why an estimate failed, as the user is told. */
enum class EstimationErrorReason {
    /** No provider chosen, or no key for it. */
    NOT_CONFIGURED,

    /** The provider rejected the key. */
    AUTH,
    RATE_LIMIT,
    OFFLINE,

    /** The provider was reached but took too long: retrying from the offline queue would not help. */
    TIMEOUT,

    /** The provider failed, declined, or cut the answer short. */
    PROVIDER,

    /** The answer was not a meal, or there was nothing to read. */
    UNREADABLE,
}

/**
 * Where a meal is in its life. Each state holds only what is valid in it: items exist only once
 * the meal is [Ready], a reason only when it [Failed]. A ready meal keeps the input it was
 * estimated from, when there was one, so it survives a save.
 */
sealed interface MealState {
    data class Pending(
        val input: MealInput,
    ) : MealState

    data class Queued(
        val input: MealInput,
    ) : MealState

    /** Estimated ingredients are held outside diary totals until explicitly accepted. */
    data class Review(val proposal: Ready) : MealState

    data class Ready(
        val items: List<MealItem>,
        val clarification: Clarification? = null,
        val input: MealInput? = null,
    ) : MealState

    data class Failed(
        val input: MealInput?,
        val reason: EstimationErrorReason,
    ) : MealState
}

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
    val state: MealState,
    val photo: String? = null,
    /** Non-null when this entry was consumed together with peer entries in the same sitting. */
    val groupId: String? = null,
) {
    val status: MealStatus
        get() =
            when (state) {
                is MealState.Pending -> MealStatus.PENDING
                is MealState.Queued -> MealStatus.QUEUED
                is MealState.Review -> MealStatus.REVIEW
                is MealState.Ready -> MealStatus.READY
                is MealState.Failed -> MealStatus.ERROR
            }

    /** The meal's items; empty until it is ready. */
    val items: List<MealItem> get() = (state as? MealState.Ready)?.items.orEmpty()

    val clarification: Clarification? get() = (state as? MealState.Ready)?.clarification

    /** What the meal is (or was) estimated from; null for meals logged without the engine. */
    val input: MealInput?
        get() =
            when (state) {
                is MealState.Pending -> state.input
                is MealState.Queued -> state.input
                is MealState.Review -> state.proposal.input
                is MealState.Ready -> state.input
                is MealState.Failed -> state.input
            }

    val errorReason: EstimationErrorReason? get() = (state as? MealState.Failed)?.reason

    /** The rounded totals the list shows for this meal. */
    val totals: RoundedNutrients get() = NutritionCalculator.mealTotals(items)

    val totalKcalRounded: Int get() = totals.kcal

    fun markPending(input: MealInput): Meal = copy(state = MealState.Pending(input))

    fun markQueued(input: MealInput): Meal = copy(state = MealState.Queued(input))

    /** Ready with [items], keeping the input the meal was estimated from. */
    fun markReady(
        items: List<MealItem>,
        clarification: Clarification? = null,
    ): Meal = copy(state = MealState.Ready(items, clarification, input))

    fun markFailed(reason: EstimationErrorReason): Meal = copy(state = MealState.Failed(input, reason))

    /**
     * The ready meal with [items] in place of its own, keeping its clarification. A meal that is
     * not ready has no items to edit and is returned as it is.
     */
    fun withItems(items: List<MealItem>): Meal =
        when (state) {
            is MealState.Ready -> {
                val changes = state.items.filterNot { it in items }
                val next =
                    state.clarification?.let { question ->
                        if (items.any { item -> state.items.none { it.id == item.id } } ||
                            question.options.any { !it.items.containsAll(changes) }
                        ) {
                            null
                        } else {
                            question.copy(
                                options =
                                    question.options.map { option ->
                                        option.copy(
                                            items =
                                                option.items.mapNotNull { old ->
                                                    if (old in changes) items.find { it.id == old.id } else old
                                                },
                                        )
                                    },
                            )
                        }
                    }
                copy(state = state.copy(items = items, clarification = next))
            }

            else -> {
                this
            }
        }

    fun withoutClarification(): Meal =
        when (state) {
            is MealState.Ready -> copy(state = state.copy(clarification = null))
            else -> this
        }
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
