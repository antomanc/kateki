package dev.antomanc.kateki.core.data.backup

import android.net.Uri
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.FoodMemoryEntity
import dev.antomanc.kateki.core.data.db.FoodPresetEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.MealEntity
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.MealWithItems
import dev.antomanc.kateki.core.data.db.NutrientsJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.db.decodeItems
import dev.antomanc.kateki.core.data.db.encodeItems
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// The backup's own DTOs, like the JSON columns: a refactor of the domain model never silently
// changes the file format. Field names are part of the format (scripts/eval_import.py reads them).

@Serializable
internal data class BackupJson(
    val format: String = BackupService.FORMAT,
    val version: Int = BackupService.VERSION,
    val exportedAt: String,
    val app: String,
    val settings: SettingsBackup,
    val meals: List<MealBackup>,
    val presets: List<PresetBackup>,
    val foodMemory: List<MemoryBackup>,
)

@Serializable
internal data class SettingsBackup(
    val theme: ThemePreference,
    val diet: DietBackup,
    val targets: TargetsBackup,
    val ai: AiBackup? = null,
    val knowsItemGestures: Boolean = false,
) {
    fun applyTo(current: UserSettings) =
        current.copy(
            theme = theme,
            diet = DietPreferences(diet.profile, diet.notes.replace('\n', ' ')),
            targets = Targets(targets.kcal, targets.protein, targets.carbs, targets.fat),
            ai = ai?.let { AiConfig(it.provider, it.model, it.baseUrl) },
            knowsItemGestures = knowsItemGestures || current.knowsItemGestures,
        )
}

@Serializable
internal data class DietBackup(
    val profile: DietaryProfile,
    val notes: String = "",
)

@Serializable
internal data class TargetsBackup(
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
)

@Serializable
internal data class AiBackup(
    val provider: AiProvider,
    val model: String,
    val baseUrl: String,
)

@Serializable
internal data class MealBackup(
    val id: Long,
    val date: String,
    val time: String,
    val timestampMs: Long,
    val title: String,
    val status: MealStatus,
    val input: String? = null,
    val photo: String? = null,
    val clarification: ClarificationJson? = null,
    val clarificationResolved: Boolean = false,
    val items: List<ItemBackup>,
)

@Serializable
internal data class ItemBackup(
    val id: Long,
    val foodKey: String? = null,
    val name: String,
    val grams: Double,
    val weightState: WeightState,
    val per100g: NutrientsBackup,
    val source: NutritionSource,
    val isAddedFat: Boolean = false,
)

@Serializable
internal data class NutrientsBackup(
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
)

@Serializable
internal data class PresetBackup(
    val id: Long,
    val name: String,
    val items: List<ItemBackup>,
    val usageCount: Int = 0,
    val lastUsedMs: Long = 0,
    val photo: String? = null,
)

@Serializable
internal data class MemoryBackup(
    val canonicalKey: String,
    val preferredName: String,
    val typicalGrams: Double,
    val weightState: WeightState,
    val foodDbId: String? = null,
    val per100g: NutrientsBackup,
    val correctionCount: Int,
    val updatedMs: Long,
)

internal fun UserSettings.toBackup() =
    SettingsBackup(
        theme = theme,
        diet = DietBackup(diet.profile, diet.notes),
        targets = TargetsBackup(targets.kcal, targets.protein, targets.carbs, targets.fat),
        ai = ai?.let { AiBackup(it.provider, it.model, it.baseUrl) },
        knowsItemGestures = knowsItemGestures,
    )

private fun MealItemEntity.toBackup() =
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

private fun MealItem.toBackup() =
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
    items = items.sortedBy { it.position }.map { it.toBackup() },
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
            // A meal caught mid-estimate or waiting for the network has nothing left to finish it
            // on this phone: it comes back as failed, and a tap retries it.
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
    PresetBackup(id, alias, decodeItems(itemsJson).map { it.toBackup() }, usageCount, lastUsedMs, photo(photoUri))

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
