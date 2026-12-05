package dev.antomanc.kateki.core.data.backup

import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.DailyTargetEntity
import dev.antomanc.kateki.core.data.db.TargetSource
import dev.antomanc.kateki.core.data.db.WeightLogEntity
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable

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
    val dailyTargets: List<DailyTargetBackup> = emptyList(),
    val weightLogs: List<WeightLogBackup> = emptyList(),
)

@Serializable
internal data class SettingsBackup(
    val theme: ThemePreference,
    val diet: DietBackup,
    val targets: TargetsBackup,
    val ai: AiBackup? = null,
    val knowsItemGestures: Boolean = false,
    val localFastPath: Boolean = true,
    val trainingTargets: TrainingTargetsBackup? = null,
    val adaptive: AdaptiveBackup? = null,
) {
    fun applyTo(current: UserSettings) =
        current.copy(
            theme = theme,
            diet = DietPreferences(diet.profile, diet.notes.replace('\n', ' ')),
            targets = Targets(targets.kcal, targets.protein, targets.carbs, targets.fat),
            ai = ai?.let { AiConfig(it.provider, it.model, it.baseUrl, it.fastModel) },
            knowsItemGestures = knowsItemGestures || current.knowsItemGestures,
            onboardingDone = true,
            localFastPath = localFastPath,
            trainingTargets =
                trainingTargets?.let {
                    TrainingTargets(
                        enabled = it.enabled,
                        training = Targets(it.training.kcal, it.training.protein, it.training.carbs, it.training.fat),
                        trainingDays = it.trainingDays.toSet(),
                    )
                } ?: TrainingTargets(),
            adaptive =
                adaptive?.let {
                    AdaptiveSettings(
                        enabled = it.enabled,
                        showTrendOnDay = it.showTrendOnDay,
                        goalMode = it.goalMode,
                        weeklyRateKg = it.weeklyRateKg,
                        proteinPerKg = it.proteinPerKg,
                    )
                } ?: AdaptiveSettings(),
        )
}

@Serializable
internal data class AdaptiveBackup(
    val enabled: Boolean = false,
    val showTrendOnDay: Boolean = true,
    val goalMode: GoalMode = GoalMode.MAINTAIN,
    val weeklyRateKg: Double = 0.0,
    val proteinPerKg: Double = AdaptiveSettings.DEFAULT_PROTEIN_PER_KG,
)

@Serializable
internal data class WeightLogBackup(
    val date: String,
    val weightKg: Double,
    val timestampMs: Long = 0L,
) {
    fun toEntity() = WeightLogEntity(dateKey = date, weightKg = weightKg, timestampMs = timestampMs)
}

internal fun WeightLogEntity.toBackup() = WeightLogBackup(date = dateKey, weightKg = weightKg, timestampMs = timestampMs)

@Serializable
internal data class TrainingTargetsBackup(
    val enabled: Boolean = false,
    val training: TargetsBackup,
    val trainingDays: List<Int> = TrainingTargets().trainingDays.sorted(),
)

@Serializable
internal data class DailyTargetBackup(
    val date: String,
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
    val source: TargetSource = TargetSource.MANUAL,
) {
    fun toEntity() = DailyTargetEntity(dateKey = date, kcal = kcal, proteinG = protein, carbsG = carbs, fatG = fat, source = source)
}

internal fun DailyTargetEntity.toBackup() =
    DailyTargetBackup(date = dateKey, kcal = kcal, protein = proteinG, carbs = carbsG, fat = fatG, source = source)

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
    val fastModel: String? = null,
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
