package dev.antomanc.kateki.core.model

/**
 * A packaged product read from the nutrition facts table on its pack, per 100 g as sold.
 * [micronutrientsPer100g] holds only what the label prints; [servingGrams] is the declared
 * serving, when the label gives one in grams.
 */
data class NutritionLabel(
    val name: String,
    val brand: String?,
    val per100g: Nutrients,
    val micronutrientsPer100g: Micronutrients,
    val servingGrams: Double?,
    val dietClass: DietClass,
)
