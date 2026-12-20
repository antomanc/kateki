package dev.antomanc.kateki.core.data.backup

import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.DayKindEntity
import dev.antomanc.kateki.core.data.db.FoodMemoryEntity
import dev.antomanc.kateki.core.data.db.FoodPresetEntity
import dev.antomanc.kateki.core.data.db.ItemJson
import dev.antomanc.kateki.core.data.db.LostFailureReason
import dev.antomanc.kateki.core.data.db.MealEntity
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.MealWithItems
import dev.antomanc.kateki.core.data.db.MemoryValuesJson
import dev.antomanc.kateki.core.data.db.NutrientsJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.toJson
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import java.time.ZoneId

internal fun UserSettings.toBackup() =
    SettingsBackup(
        theme = theme,
        agentMemory = agentMemory,
        diet = DietBackup(diet.profile, diet.notes),
        ai = ai?.let { AiBackup(it.provider, it.model, it.baseUrl, it.fastModel) },
        knowsItemGestures = knowsItemGestures,
        plan = plan.toBackup(),
        supplements = supplements.map { it.toJson() },
    )

internal fun DayKindEntity.toBackup() = DayKindBackup(dateKey, kind)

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
    groupId = meal.groupId,
    items = items.sortedBy { it.position }.map { it.toItemBackup() },
)

internal fun MealBackup.toEntity(photo: (String?) -> String?): Pair<MealEntity, List<MealItemEntity>> {
    // An estimate in flight when the backup was taken will not finish: it restores as failed,
    // and a backup carries no failure reason.
    val restored = if (status == MealStatus.PENDING || status == MealStatus.QUEUED) MealStatus.ERROR else status
    val entity =
        MealEntity(
            id = id,
            timestampMs = timestampMs,
            dateKey = date,
            title = title,
            photoUri = photo(this.photo),
            rawInput = input,
            status = restored,
            errorMessage = LostFailureReason.name.takeIf { restored == MealStatus.ERROR },
            clarificationJson = clarification?.let { StorageJson.encodeToString(ClarificationJson.serializer(), it) },
            clarificationResolved = clarificationResolved,
            groupId = groupId,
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
                nutrientsPer100gJson = item.nutrients?.let { StorageJson.encodeToString(NutrientMap, it) },
            )
        }
    return entity to rows
}

// Items and memories are copied as their stored DTOs, so "not looked up yet" (null nutrients)
// survives a round trip and the backfill still finds them.
private val ItemList = ListSerializer(ItemJson.serializer())
private val NutrientMap = MapSerializer(String.serializer(), Double.serializer())

internal fun FoodPresetEntity.toBackup(photo: (String?) -> String?) =
    PresetBackup(
        id,
        alias,
        StorageJson.decodeFromString(ItemList, itemsJson).map { it.toItemBackup() },
        usageCount,
        lastUsedMs,
        photo(photoUri),
    )

internal fun PresetBackup.toEntity(photo: (String?) -> String?) =
    FoodPresetEntity(
        id,
        name,
        StorageJson.encodeToString(ItemList, items.map { it.toItemJson() }),
        usageCount,
        lastUsedMs,
        photo(this.photo),
    )

internal fun FoodMemoryEntity.toBackup(): MemoryBackup {
    val values = StorageJson.decodeFromString(MemoryValuesJson.serializer(), macrosPer100gJson)
    return MemoryBackup(
        canonicalKey,
        preferredName,
        typicalGrams,
        weightState,
        foodDbId,
        NutrientsBackup(values.kcal, values.p, values.c, values.f),
        correctionCount,
        updatedMs,
        values.nutrients,
    )
}

internal fun MemoryBackup.toEntity() =
    FoodMemoryEntity(
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        macrosPer100gJson =
            StorageJson.encodeToString(
                MemoryValuesJson.serializer(),
                MemoryValuesJson(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat, nutrients),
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
        nutrientsPer100gJson?.let { StorageJson.decodeFromString(NutrientMap, it) },
    )

private fun ItemJson.toItemBackup() =
    ItemBackup(id, key, name, grams, state, NutrientsBackup(per100g.kcal, per100g.p, per100g.c, per100g.f), source, addedFat, nutrients)

private fun ItemBackup.toItemJson() =
    ItemJson(
        id,
        foodKey ?: name,
        name,
        grams,
        NutrientsJson(per100g.kcal, per100g.protein, per100g.carbs, per100g.fat),
        weightState,
        source,
        isAddedFat,
        nutrients,
    )
