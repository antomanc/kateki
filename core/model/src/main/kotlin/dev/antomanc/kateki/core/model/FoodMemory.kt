package dev.antomanc.kateki.core.model

/**
 * A packaged product scanned from its barcode or nutrition label (`user_food_memory`), kept so
 * the engine can ground to its exact label values per 100 g whenever the user logs or plans it
 * by name (SPEC §5.1–5.2). Grams are never imposed on the AI.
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

    companion object {
        /** Canonical key prefix shared by Open Food Facts and label-scanned products. */
        const val SCANNED_PREFIX = "off_"

        /** True when [canonicalKey] belongs to a scanned/labeled packaged product. */
        fun isScannedKey(canonicalKey: String): Boolean = canonicalKey.startsWith(SCANNED_PREFIX)

        /** A product remembered from its barcode or label, carrying its label values per 100 g. */
        fun fromProduct(
            item: MealItem,
            nowMs: Long,
        ): FoodMemory =
            FoodMemory(
                canonicalKey = item.foodKey,
                preferredName = item.name,
                typicalGrams = item.grams,
                weightState = item.weightState,
                foodDbId = item.foodKey,
                per100g = item.per100g,
                correctionCount = 0,
                updatedMs = nowMs,
                micronutrientsPer100g = item.micronutrientsPer100g,
            )
    }
}
