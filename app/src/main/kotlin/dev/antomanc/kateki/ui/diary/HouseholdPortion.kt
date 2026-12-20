package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.MealItem
import kotlin.math.round

private const val ENERGY_BUCKET = 10.0

internal typealias HouseholdPortion = dev.antomanc.kateki.core.model.HouseholdPortion

/** Keep the highest ranked representative first. All other variants remain available. */
internal fun List<MealItem>.representatives(): List<MealItem> =
    distinctBy {
        val n = it.per100g
        val family =
            it.name
                .lowercase()
                .substringBefore(',')
                .trim()
        listOf(family, it.weightState, round(n.protein), round(n.carbs), round(n.fat), round(n.kcal / ENERGY_BUCKET))
    }
