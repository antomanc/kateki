package dev.antomanc.kateki.core.data.db

import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.Preset
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Domain model <-> Room rows. JSON columns are encoded in JsonColumns.kt.

internal fun LocalDate.toKey(): String = toString()

internal fun Meal.toEntity(
    date: LocalDate,
    zone: ZoneId,
    clarificationResolved: Boolean,
) = MealEntity(
    id = id,
    timestampMs =
        date
            .atTime(time)
            .atZone(zone)
            .toInstant()
            .toEpochMilli(),
    dateKey = date.toKey(),
    title = title,
    photoUri = photo,
    rawInput = input?.text,
    status = status,
    errorMessage = errorReason?.name,
    clarificationJson = ((state as? MealState.Review)?.proposal?.clarification ?: clarification)?.encode(),
    clarificationResolved = clarificationResolved,
    groupId = groupId,
)

internal fun MealItem.toEntity(
    mealId: Long,
    position: Int,
) = MealItemEntity(
    id = id,
    mealId = mealId,
    position = position,
    name = name,
    foodDbId = foodKey,
    grams = grams,
    weightState = weightState,
    kcalPer100g = per100g.kcal,
    proteinPer100g = per100g.protein,
    carbsPer100g = per100g.carbs,
    fatPer100g = per100g.fat,
    isAddedFat = isAddedFat,
    source = source,
    nutrientsPer100gJson = encodeNutrients(micronutrientsPer100g),
)

internal fun MealItemEntity.toModel() =
    MealItem(
        id = id,
        foodKey = foodDbId ?: name,
        name = name,
        grams = grams,
        per100g = Nutrients(kcalPer100g, proteinPer100g, carbsPer100g, fatPer100g),
        weightState = weightState,
        source = source,
        isAddedFat = isAddedFat,
        micronutrientsPer100g = decodeNutrients(nutrientsPer100gJson),
    )

internal fun MealWithItems.toModel(zone: ZoneId): Meal =
    Meal(
        id = meal.id,
        time = Instant.ofEpochMilli(meal.timestampMs).atZone(zone).toLocalTime(),
        title = meal.title,
        state = stateOf(meal, items),
        photo = meal.photoUri,
        groupId = meal.groupId,
    )

/**
 * The row's columns as one [MealState]. A row waiting for an estimate without its input (never
 * written by the app) has nothing to estimate from and reads as failed, and an error message
 * this version does not know reads as [LostFailureReason].
 */
private fun stateOf(
    meal: MealEntity,
    items: List<MealItemEntity>,
): MealState {
    val input = meal.rawInput?.let { MealInput(it, photoUri = meal.photoUri) }
    return when (meal.status) {
        MealStatus.READY, MealStatus.REVIEW -> {
            val ready =
                MealState.Ready(
                    items = items.sortedBy { it.position }.map { it.toModel() },
                    clarification = meal.clarificationJson?.let(::decodeClarification),
                    input = input,
                )
            if (meal.status == MealStatus.REVIEW) MealState.Review(ready) else ready
        }

        MealStatus.PENDING -> {
            input?.let(MealState::Pending) ?: MealState.Failed(null, EstimationErrorReason.UNREADABLE)
        }

        MealStatus.QUEUED -> {
            input?.let(MealState::Queued) ?: MealState.Failed(null, EstimationErrorReason.UNREADABLE)
        }

        MealStatus.ERROR -> {
            MealState.Failed(input, reasonOf(meal.errorMessage))
        }
    }
}

/** The reason an `ERROR` row stores, by name. */
internal fun reasonOf(errorMessage: String?): EstimationErrorReason =
    EstimationErrorReason.entries.firstOrNull { it.name == errorMessage } ?: LostFailureReason

/**
 * What a failed meal whose reason was lost (a restored backup, an older row) reads as: the
 * plain "tap to retry" the row shows for a meal that could not reach its provider.
 */
internal val LostFailureReason = EstimationErrorReason.OFFLINE

internal fun Preset.toEntity(
    usageCount: Int,
    lastUsedMs: Long,
) = FoodPresetEntity(id, name, encodeItems(items), usageCount, lastUsedMs, photo)

internal fun FoodPresetEntity.toModel() = Preset(id, alias, decodeItems(itemsJson), photoUri)

internal fun FoodMemory.toEntity(id: Long) =
    FoodMemoryEntity(
        id = id,
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        macrosPer100gJson =
            StorageJson.encodeToString(
                MemoryValuesJson(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat, micronutrientsPer100g.toKeyed()),
            ),
        correctionCount = correctionCount,
        updatedMs = updatedMs,
    )

internal fun FoodMemoryEntity.toModel(): FoodMemory {
    val values = StorageJson.decodeFromString<MemoryValuesJson>(macrosPer100gJson)
    return FoodMemory(
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        per100g = Nutrients(values.kcal, values.p, values.c, values.f),
        correctionCount = correctionCount,
        updatedMs = updatedMs,
        micronutrientsPer100g = values.nutrients.toMicronutrients(),
    )
}
