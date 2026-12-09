package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionSource

/** The ref prefixes the model sees, one per kind of verified food. */
internal object Refs {
    const val DB = "db:"
    const val MEMORY = "mem:"
    const val PRESET = "preset:"
    const val BRANDED = "off:"
    const val CURRENT = "item:"

    /** A product scanned for the meal planner, with its label values. */
    const val SCANNED = "scan:"

    /** Food keys of AI estimates, so memory can still learn their portions. */
    const val ESTIMATE = "ai:"

    fun known(candidate: FoodCandidate): KnownFood =
        KnownFood(
            key = candidate.id,
            per100g = candidate.per100g,
            weightState = candidate.weightState,
            yieldFactor = candidate.yieldFactor,
            source = candidate.source,
            dietClass = candidate.dietClass,
            micronutrientsPer100g = candidate.micronutrientsPer100g,
        )

    fun known(memory: FoodMemory): KnownFood =
        KnownFood(
            key = memory.canonicalKey,
            per100g = memory.per100g,
            weightState = memory.weightState,
            yieldFactor = null,
            source = NutritionSource.PRESET,
            dietClass = null,
            micronutrientsPer100g = memory.micronutrientsPer100g,
        )

    /** A preset's or the current meal's item keeps its own key, values and source. */
    fun known(item: MealItem): KnownFood =
        KnownFood(
            key = item.foodKey,
            per100g = item.per100g,
            weightState = item.weightState,
            yieldFactor = null,
            source = item.source,
            dietClass = null,
            micronutrientsPer100g = item.micronutrientsPer100g,
        )
}
