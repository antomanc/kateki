package dev.antomanc.kateki.core.data.backup

import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.FoodMemoryEntity
import dev.antomanc.kateki.core.data.db.FoodPresetEntity
import dev.antomanc.kateki.core.data.db.MealEntity
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.MealWithItems
import dev.antomanc.kateki.core.data.db.NutrientsJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.db.decodeItems
import dev.antomanc.kateki.core.data.db.encodeItems
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.UserSettings
import java.time.Instant
import java.time.ZoneId

internal fun UserSettings.toBackup() =
    SettingsBackup(
        theme = theme,
        diet = DietBackup(diet.profile, diet.notes),
        targets = TargetsBackup(targets.kcal, targets.protein, targets.carbs, targets.fat),
        ai = ai?.let { AiBackup(it.provider, it.model, it.baseUrl, it.fastModel) },
        knowsItemGestures = knowsItemGestures,
        localFastPath = localFastPath,
        trainingTargets =
            TrainingTargetsBackup(
                enabled = trainingTargets.enabled,
                training =
                    TargetsBackup(
                        trainingTargets.training.kcal,
                        trainingTargets.training.protein,
                        trainingTargets.training.carbs,
                        trainingTargets.training.fat,
                    ),
                trainingDays = trainingTargets.trainingDays.sorted(),
            ),
        adaptive =
            AdaptiveBackup(
                enabled = adaptive.enabled,
                showTrendOnDay = adaptive.showTrendOnDay,
                goalMode = adaptive.goalMode,
                weeklyRateKg = adaptive.weeklyRateKg,
                proteinPerKg = adaptive.proteinPerKg,
            ),
    )

internal fun MealWithItems.toBackup(
    zone: ZoneId,
    photo: (String?) -> String?,
) = MealBackup(
    id = meal.id,
    date = meal.dateKey,
    time =
        Instant
            .ofEpochMilli(meal.timestampMs)
            .atZone(zone)
            .toLocalTime()
            .toString(),
    timestampMs = meal.timestampMs,
    title = meal.title,
    status = meal.status,
    input = meal.rawInput,
    photo = photo(meal.photoUri),
    clarification = meal.clarificationJson?.let { StorageJson.decodeFromString(ClarificationJson.serializer(), it) },
    clarificationResolved = meal.clarificationResolved,
    items = items.sortedBy { it.position }.map { it.toItemBackup() },
)

internal fun MealBackup.toEntity(photo: (String?) -> String?): Pair<MealEntity, List<MealItemEntity>> {
    val entity =
        MealEntity(
            id = id,
            timestampMs = timestampMs,
            dateKey = date,
            title = title,
            photoUri = photo(this.photo),
            rawInput = input,
            status = if (status == MealStatus.PENDING || status == MealStatus.QUEUED) MealStatus.ERROR else status,
            errorMessage = null,
            clarificationJson = clarification?.let { StorageJson.encodeToString(ClarificationJson.serializer(), it) },
            clarificationResolved = clarificationResolved,
        )
    val rows =
        items.mapIndexed { position, item ->
            MealItemEntity(
                id = item.id,
                mealId = id,
                position = position,
                name = item.name,
                foodDbId = item.foodKey,
                grams = item.grams,
                weightState = item.weightState,
                kcalPer100g = item.per100g.kcal,
                proteinPer100g = item.per100g.protein,
                carbsPer100g = item.per100g.carbs,
                fatPer100g = item.per100g.fat,
                isAddedFat = item.isAddedFat,
                source = item.source,
            )
        }
    return entity to rows
}

internal fun FoodPresetEntity.toBackup(photo: (String?) -> String?) =
    PresetBackup(id, alias, decodeItems(itemsJson).map { it.toItemBackup() }, usageCount, lastUsedMs, photo(photoUri))

internal fun PresetBackup.toEntity(photo: (String?) -> String?) =
    FoodPresetEntity(id, name, encodeItems(items.map { it.toModel() }), usageCount, lastUsedMs, photo(this.photo))

internal fun FoodMemoryEntity.toBackup() =
    MemoryBackup(
        canonicalKey,
        preferredName,
        typicalGrams,
        weightState,
        foodDbId,
        StorageJson.decodeFromString(NutrientsJson.serializer(), macrosPer100gJson).let { NutrientsBackup(it.kcal, it.p, it.c, it.f) },
        correctionCount,
        updatedMs,
    )

internal fun MemoryBackup.toEntity() =
    FoodMemoryEntity(
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        macrosPer100gJson =
            StorageJson.encodeToString(
                NutrientsJson.serializer(),
                NutrientsJson(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat),
            ),
        correctionCount = correctionCount,
        updatedMs = updatedMs,
    )

private fun MealItemEntity.toItemBackup() =
    ItemBackup(
        id,
        foodDbId,
        name,
        grams,
        weightState,
        NutrientsBackup(kcalPer100g, proteinPer100g, carbsPer100g, fatPer100g),
        source,
        isAddedFat,
    )

private fun MealItem.toItemBackup() =
    ItemBackup(
        id,
        foodKey,
        name,
        grams,
        weightState,
        NutrientsBackup(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat),
        source,
        isAddedFat,
    )

private fun ItemBackup.toModel() =
    MealItem(
        id,
        foodKey ?: name,
        name,
        grams,
        Nutrients(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat),
        weightState,
        source,
        isAddedFat,
    )
