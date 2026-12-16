package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients

/** Round at the same boundaries as the diary. A reviewed estimate keeps its ingredients together. */
internal fun List<PlateEntry>.mealBatches() = groupBy { it.estimate?.id ?: it.id }.values

internal fun List<PlateEntry>.plateTotals(): RoundedNutrients =
    mealBatches().fold(RoundedNutrients.ZERO) { total, batch ->
        total + NutritionCalculator.mealTotals(batch.map { it.item })
    }
