package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.Preset
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val syncTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

fun SyncMealItem.toDomain(id: Long = 0L): MealItem =
    MealItem(
        id = id,
        foodKey = foodKey,
        name = name,
        grams = grams,
        per100g = Nutrients(kcalPer100g, proteinPer100g, carbsPer100g, fatPer100g),
        weightState = weightState,
        source = source,
        isAddedFat = isAddedFat,
        micronutrientsPer100g = nutrientsPer100g.toMicronutrients(),
    )

fun MealItem.toSyncItem(): SyncMealItem = toSync()

fun Meal.toSyncMeal(date: LocalDate): SyncMeal {
    val isReady = status == MealStatus.READY
    val safeTitle = if (isReady) title else ""
    val safeItems = if (isReady) items.map { it.toSync() } else emptyList()
    val syncMeal =
        SyncMeal(
            id = id.toString(),
            date = date.toString(),
            time = time.format(syncTimeFormat),
            title = safeTitle,
            // Snapshot V1 readers only know the original four statuses. Review stays on the phone.
            status = if (status == MealStatus.REVIEW) MealStatus.PENDING else status,
            groupId = groupId,
            items = safeItems,
        )
    return syncMeal.copy(fingerprint = SyncFingerprint.of(syncMeal))
}

fun SyncMeal.toDomain(): Meal {
    val parsedId = id.toLongOrNull() ?: id.hashCode().toLong()
    val parsedTime = LocalTime.parse(time)
    val domainItems = items.mapIndexed { idx, item -> item.toDomain(id = idx.toLong() + 1L) }
    val mealState =
        when (status) {
            MealStatus.REVIEW -> MealState.Review(MealState.Ready(domainItems))
            MealStatus.READY -> MealState.Ready(items = domainItems)
            MealStatus.PENDING -> MealState.Pending(MealInput(title))
            MealStatus.QUEUED -> MealState.Queued(MealInput(title))
            MealStatus.ERROR -> MealState.Failed(MealInput(title), EstimationErrorReason.PROVIDER)
        }
    return Meal(
        id = parsedId,
        time = parsedTime,
        title = title,
        state = mealState,
        groupId = groupId,
    )
}

fun SyncMealDraft.toDomain(
    id: Long,
    itemIdStart: Long = 1L,
): Meal =
    Meal(
        id = id,
        time = LocalTime.parse(time),
        title = title,
        state = MealState.Ready(items = items.mapIndexed { idx, item -> item.toDomain(itemIdStart + idx) }),
        groupId = groupId,
    )

fun SyncPreset.toDomain(): Preset =
    Preset(
        id = id.toLongOrNull() ?: id.hashCode().toLong(),
        name = name,
        items = items.mapIndexed { idx, item -> item.toDomain(idx.toLong() + 1L) },
    )

fun Preset.toSyncPreset(): SyncPreset =
    SyncPreset(
        id = id.toString(),
        name = name,
        items = items.map { it.toSync() },
    )

fun SyncFoodMemory.toDomain(): FoodMemory =
    FoodMemory(
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        per100g = Nutrients(kcalPer100g, proteinPer100g, carbsPer100g, fatPer100g),
        correctionCount = correctionCount,
        updatedMs = updatedMs,
        micronutrientsPer100g = nutrientsPer100g.toMicronutrients(),
    )

fun FoodMemory.toSyncMemory(): SyncFoodMemory =
    SyncFoodMemory(
        canonicalKey = canonicalKey,
        preferredName = preferredName,
        typicalGrams = typicalGrams,
        weightState = weightState,
        foodDbId = foodDbId,
        kcalPer100g = per100g.kcal,
        proteinPer100g = per100g.protein,
        carbsPer100g = per100g.carbs,
        fatPer100g = per100g.fat,
        nutrientsPer100g = micronutrientsPer100g.amounts.entries.associate { (k, v) -> k.key to v },
        correctionCount = correctionCount,
        updatedMs = updatedMs,
    )

private fun Map<String, Double>.toMicronutrients(): Micronutrients {
    if (isEmpty()) return Micronutrients.UNKNOWN
    val parsed = entries.mapNotNull { (key, value) -> Nutrient.fromKey(key)?.let { it to value } }.toMap()
    return if (parsed.isEmpty()) Micronutrients.UNKNOWN else Micronutrients(parsed)
}
