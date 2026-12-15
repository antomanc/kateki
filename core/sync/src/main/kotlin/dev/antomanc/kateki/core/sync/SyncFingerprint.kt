package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Canonical SHA-256 fingerprint for optimistic concurrency on meal delete/replace commands.
 * Computed identically on Android (from domain [Meal]) and on the MCP server (from [SyncMeal]).
 */
object SyncFingerprint {
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun of(
        date: LocalDate,
        meal: Meal,
    ): String {
        val isReady = meal.status == MealStatus.READY
        return compute(
            date = date.toString(),
            time = meal.time.format(TIME_FORMAT),
            title = if (isReady) meal.title else "",
            status = meal.status,
            groupId = meal.groupId,
            items = if (isReady) meal.items.map { it.toSync() } else emptyList(),
        )
    }

    fun of(meal: SyncMeal): String =
        compute(
            date = meal.date,
            time = meal.time,
            title = meal.title,
            status = meal.status,
            groupId = meal.groupId,
            items = meal.items,
        )

    fun of(draft: SyncMealDraft): String =
        compute(
            date = draft.date,
            time = draft.time,
            title = draft.title,
            status = MealStatus.READY,
            groupId = draft.groupId,
            items = draft.items,
        )

    private fun compute(
        date: String,
        time: String,
        title: String,
        status: MealStatus,
        groupId: String?,
        items: List<SyncMealItem>,
    ): String {
        val canonical =
            buildString {
                append(date).append('|')
                append(time).append('|')
                append(title).append('|')
                append(status.name).append('|')
                append(groupId.orEmpty()).append('\n')
                for (item in items) {
                    appendItem(item)
                }
            }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return "sha256:" + digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun StringBuilder.appendItem(item: SyncMealItem) {
        append(item.foodKey).append('|')
        append(item.name).append('|')
        append(fmt(item.grams)).append('|')
        append(item.weightState.name).append('|')
        append(fmt(item.kcalPer100g)).append('|')
        append(fmt(item.proteinPer100g)).append('|')
        append(fmt(item.carbsPer100g)).append('|')
        append(fmt(item.fatPer100g)).append('|')
        append(item.isAddedFat).append('|')
        append(item.source.name).append('|')
        item.nutrientsPer100g.entries
            .sortedBy { it.key }
            .forEach { (k, v) -> append(k).append('=').append(fmt(v)).append(',') }
        append('\n')
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.4f", if (value == 0.0) 0.0 else value)
}

internal fun MealItem.toSync(): SyncMealItem =
    SyncMealItem(
        foodKey = foodKey,
        name = name,
        grams = grams,
        weightState = weightState,
        kcalPer100g = per100g.kcal,
        proteinPer100g = per100g.protein,
        carbsPer100g = per100g.carbs,
        fatPer100g = per100g.fat,
        isAddedFat = isAddedFat,
        source = source,
        nutrientsPer100g = micronutrientsPer100g.amounts.entries.associate { (k, v) -> k.key to v },
    )
