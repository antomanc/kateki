package dev.antomanc.kateki.core.model

/**
 * What the app has learned about one food from the user's corrections (`user_food_memory`).
 * [typicalGrams] converges on the portions the user confirms; the engine injects the most
 * corrected entries into its prompt so the next estimate starts from them (SPEC §5.1–5.2).
 */
data class FoodMemory(
    val canonicalKey: String,
    val preferredName: String,
    val typicalGrams: Double,
    val weightState: WeightState,
    val foodDbId: String?,
    val per100g: Nutrients,
    val correctionCount: Int,
    val updatedMs: Long,
    val micronutrientsPer100g: Micronutrients = Micronutrients.UNKNOWN,
) {
    /** The food key its diet class is known by: the table row when it has one. */
    val dietKey: String get() = foodDbId ?: canonicalKey
}

/**
 * How a portion estimate moves with each correction: the first one replaces it, the next
 * ones average in, and from the fourth on each counts a fixed quarter. Recent habits win
 * without one odd day erasing the history.
 */
object PortionLearning {
    const val WINDOW = 4

    fun next(
        typicalGrams: Double,
        correctionCount: Int,
        observedGrams: Double,
    ): Double {
        val weight = 1.0 / minOf(correctionCount + 1, WINDOW)
        return typicalGrams + (observedGrams - typicalGrams) * weight
    }

    /**
     * A product logged from its barcode or label, before any correction: its pack portion, with no
     * correction counted, so the first real one replaces it.
     */
    fun product(
        item: MealItem,
        nowMs: Long,
    ): FoodMemory = learn(memory = null, item = item, observedGrams = item.grams, nowMs = nowMs).copy(correctionCount = 0)

    /** The memory after one more observation of [item], or a new memory if there was none. */
    fun learn(
        memory: FoodMemory?,
        item: MealItem,
        observedGrams: Double,
        nowMs: Long,
    ): FoodMemory =
        FoodMemory(
            canonicalKey = item.foodKey,
            preferredName = item.name,
            typicalGrams = memory?.let { next(it.typicalGrams, it.correctionCount, observedGrams) } ?: observedGrams,
            weightState = item.weightState,
            foodDbId = item.foodKey,
            per100g = item.per100g,
            correctionCount = (memory?.correctionCount ?: 0) + 1,
            updatedMs = nowMs,
            micronutrientsPer100g = item.micronutrientsPer100g,
        )
}
