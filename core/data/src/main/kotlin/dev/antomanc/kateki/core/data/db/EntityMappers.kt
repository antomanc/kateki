package dev.antomanc.kateki.core.data.db

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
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
    errorMessage = errorMessage,
    clarificationJson = clarification?.encode(),
    clarificationResolved = clarificationResolved,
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
        items = items.sortedBy { it.position }.map { it.toModel() },
        status = meal.status,
        photo = meal.photoUri,
        clarification = meal.clarificationJson?.let(::decodeClarification),
        input = meal.rawInput?.let { MealInput(it, photoUri = meal.photoUri) },
        errorMessage = meal.errorMessage,
    )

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
