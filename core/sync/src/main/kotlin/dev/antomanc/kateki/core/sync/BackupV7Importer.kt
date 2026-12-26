package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipInputStream

/**
 * Pure JVM importer that reads a Kateki backup (`kateki-backup.zip` or `kateki-backup.json`,
 * v1–v10) into a clean [SyncSnapshotV1] for isolated simulation mode. Mirrors `BackupFormat.kt`
 * flat fields while stripping photos, AI config, and raw prompts.
 */
object BackupV7Importer {
    private const val BACKUP_JSON_ENTRY = "kateki-backup.json"
    const val SIMULATION_DEVICE_ID = "simulation"
    const val SIMULATION_EPOCH = "simulation-v1"
    private const val LEGACY_BUDGET_DATE = "2000-01-01"
    private const val DEFAULT_KCAL = 2_000
    private const val DEFAULT_PROTEIN = 140
    private const val DEFAULT_CARBS = 220
    private const val DEFAULT_FAT = 65

    private val codec =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

    fun importFile(
        file: File,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): SyncSnapshotV1 {
        val raw =
            if (file.name.endsWith(".zip", ignoreCase = true)) {
                extractBackupJson(file)
            } else {
                file.readText(Charsets.UTF_8)
            }
        return importJson(raw, zoneId)
    }

    fun importJson(
        rawJson: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): SyncSnapshotV1 {
        val dto = codec.decodeFromString(RawBackupFile.serializer(), rawJson)
        require(dto.format == "kateki-backup") { "Unsupported backup format: ${dto.format}" }
        val budgets =
            dto.planBudgets.map { it.toSync() }.ifEmpty {
                val legacy = dto.settings.targets
                listOf(
                    SyncPlanBudget(
                        effectiveFrom = LEGACY_BUDGET_DATE,
                        kcal = legacy?.kcal ?: DEFAULT_KCAL,
                        protein = legacy?.protein ?: DEFAULT_PROTEIN,
                        carbs = legacy?.carbs ?: DEFAULT_CARBS,
                        fat = legacy?.fat ?: DEFAULT_FAT,
                    ),
                )
            }
        return SyncSnapshotV1(
            deviceId = SIMULATION_DEVICE_ID,
            syncEpoch = SIMULATION_EPOCH,
            snapshotRevision = 1L,
            capturedAt = dto.exportedAt ?: Instant.now().toString(),
            zoneId = zoneId.id,
            settings = dto.settings.toSync(),
            agentMemory = dto.settings.agentMemory,
            capabilities = setOf(AGENT_MEMORY, MEAL_BATCH, LABEL_NUTRIENTS),
            meals = dto.meals.map { it.toSync() },
            presets = dto.presets.map { it.toSync() },
            foodMemory = dto.foodMemory.map { it.toSync() },
            weightLogs = dto.weightLogs.map { SyncWeightLog(it.date, it.weightKg, it.timestampMs) },
            planBudgets = budgets,
            dayKinds = dto.dayKinds.map { SyncDayKind(it.date, it.kind) },
            phases = dto.phases.map { it.toSync() },
            checkInLogs = dto.checkInLogs.map { it.toSync() },
        )
    }

    private fun extractBackupJson(zipFile: File): String {
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == BACKUP_JSON_ENTRY) return zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        error("Backup archive ${zipFile.name} does not contain $BACKUP_JSON_ENTRY")
    }
}

@Serializable
private data class RawBackupFile(
    val format: String = "",
    val exportedAt: String? = null,
    val settings: RawBackupSettings = RawBackupSettings(),
    val meals: List<RawBackupMeal> = emptyList(),
    val presets: List<RawBackupPreset> = emptyList(),
    val foodMemory: List<RawBackupFoodMemory> = emptyList(),
    val weightLogs: List<RawBackupWeight> = emptyList(),
    val planBudgets: List<RawBackupBudget> = emptyList(),
    val dayKinds: List<RawBackupDayKind> = emptyList(),
    val phases: List<RawBackupPhase> = emptyList(),
    val checkInLogs: List<RawBackupCheckIn> = emptyList(),
)

@Serializable
private data class RawBackupSettings(
    val agentMemory: Map<String, String> = emptyMap(),
    val diet: RawBackupDiet = RawBackupDiet(),
    val plan: RawBackupPlan? = null,
    val supplements: List<RawBackupSupplement>? = null,
    val targets: RawBackupTargets? = null,
) {
    fun toSync() =
        SyncSettings(
            dietProfile = diet.profile,
            dietNotes = diet.notes,
            plan = plan?.toSync() ?: SyncPlanSettings(),
            supplements =
                supplements.orEmpty().map {
                    SyncSupplement(it.id.toString(), it.name, it.doses, it.days, it.since, it.until)
                },
        )
}

@Serializable
private data class RawBackupDiet(
    val profile: DietaryProfile = DietaryProfile.OMNIVORE,
    val notes: String = "",
)

@Serializable
private data class RawBackupTargets(
    val kcal: Int = 2_000,
    val protein: Int = 140,
    val carbs: Int = 220,
    val fat: Int = 65,
)

/** Matches `PlanBackup` in `BackupFormat.kt` (flat fields). */
@Serializable
private data class RawBackupPlan(
    val mode: PlanMode = PlanMode.MANUAL,
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Int? = null,
    val activity: ActivityLevel? = null,
    val direction: GoalDirection = GoalDirection.MAINTAIN,
    val weeklyRatePct: Double = 0.5,
    val targetWeightKg: Double? = null,
    val proteinPerKg: Double = 1.8,
    val macroStyle: MacroStyle = MacroStyle.BALANCED,
    val customFat: Boolean = false,
    val checkInDay: Int = 1,
    val lastCheckIn: String? = null,
    val experience: TrainingExperience? = null,
    val bodyFatPct: Double? = null,
    val autoMacros: Boolean = true,
    val dismissedGuardrails: Map<String, Int> = emptyMap(),
    val intakeReviews: Map<String, IntakeReview> = emptyMap(),
) {
    fun toSync() =
        SyncPlanSettings(
            mode = mode,
            sex = sex,
            birthYear = birthYear,
            heightCm = heightCm,
            activity = activity,
            experience = experience,
            bodyFatPct = bodyFatPct,
            goalDirection = direction,
            weeklyRatePct = weeklyRatePct,
            targetWeightKg = targetWeightKg,
            proteinPerKg = proteinPerKg,
            macroStyle = macroStyle,
            customFat = customFat,
            checkInDay = checkInDay,
            lastCheckIn = lastCheckIn,
            autoMacros = autoMacros,
            dismissedGuardrails = dismissedGuardrails,
            intakeReviews = intakeReviews,
        )
}

@Serializable
private data class RawBackupSupplement(
    val id: Long = 0L,
    val name: String,
    val doses: Map<String, Double> = emptyMap(),
    val days: List<Int> = emptyList(),
    val since: String,
    val until: String? = null,
)

@Serializable
private data class RawBackupMacros(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
)

@Serializable
private data class RawBackupMeal(
    val id: Long = 0L,
    val date: String,
    val time: String,
    val title: String,
    val status: MealStatus = MealStatus.READY,
    val groupId: String? = null,
    val items: List<RawBackupMealItem> = emptyList(),
) {
    fun toSync(): SyncMeal {
        val isReady = status == MealStatus.READY
        val meal =
            SyncMeal(
                id = id.toString(),
                date = date,
                time = time,
                title = if (isReady) title else "",
                status = status,
                groupId = groupId,
                items = if (isReady) items.map { it.toSync() } else emptyList(),
            )
        return meal.copy(fingerprint = SyncFingerprint.of(meal))
    }
}

@Serializable
private data class RawBackupMealItem(
    val name: String,
    val foodDbId: String? = null,
    val foodKey: String? = null,
    val grams: Double,
    val weightState: WeightState = WeightState.AS_SERVED,
    val per100g: RawBackupMacros? = null,
    val kcalPer100g: Double? = null,
    val proteinPer100g: Double? = null,
    val carbsPer100g: Double? = null,
    val fatPer100g: Double? = null,
    val isAddedFat: Boolean = false,
    val source: NutritionSource = NutritionSource.AI_ESTIMATE,
    val nutrients: Map<String, Double>? = null,
) {
    fun toSync() =
        SyncMealItem(
            foodKey = foodKey ?: foodDbId ?: name.lowercase(),
            name = name,
            grams = grams,
            weightState = weightState,
            kcalPer100g = kcalPer100g ?: per100g?.kcal ?: 0.0,
            proteinPer100g = proteinPer100g ?: per100g?.protein ?: 0.0,
            carbsPer100g = carbsPer100g ?: per100g?.carbs ?: 0.0,
            fatPer100g = fatPer100g ?: per100g?.fat ?: 0.0,
            isAddedFat = isAddedFat,
            source = source,
            nutrientsPer100g = nutrients.orEmpty(),
        )
}

@Serializable
private data class RawBackupPreset(
    val id: Long = 0L,
    val alias: String? = null,
    val name: String? = null,
    val items: List<RawBackupMealItem> = emptyList(),
) {
    fun toSync() = SyncPreset(id.toString(), name ?: alias.orEmpty(), items.map { it.toSync() })
}

@Serializable
private data class RawBackupFoodMemory(
    val canonicalKey: String,
    val preferredName: String,
    val typicalGrams: Double = 100.0,
    val weightState: WeightState = WeightState.AS_SERVED,
    val foodDbId: String? = null,
    val per100g: RawBackupMacros = RawBackupMacros(),
    val nutrients: Map<String, Double>? = null,
    val correctionCount: Int = 0,
    val updatedMs: Long = 0L,
) {
    fun toSync() =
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
            nutrientsPer100g = nutrients.orEmpty(),
            correctionCount = correctionCount,
            updatedMs = updatedMs,
        )
}

@Serializable
private data class RawBackupWeight(
    val date: String,
    val weightKg: Double,
    val timestampMs: Long = 0L,
)

/** Matches `PlanBudgetBackup` in `BackupFormat.kt` (flat training fields). */
@Serializable
private data class RawBackupBudget(
    val effectiveFrom: String,
    val average: RawBackupTargets = RawBackupTargets(),
    val trainingEnabled: Boolean = false,
    val trainingDays: List<Int> = emptyList(),
    val trainingBonusPct: Int = 15,
    val origin: BudgetOrigin = BudgetOrigin.MANUAL,
) {
    fun toSync() =
        SyncPlanBudget(
            effectiveFrom = effectiveFrom,
            kcal = average.kcal,
            protein = average.protein,
            carbs = average.carbs,
            fat = average.fat,
            trainingEnabled = trainingEnabled,
            trainingDays = trainingDays,
            trainingBonusPct = trainingBonusPct,
            origin = origin,
        )
}

@Serializable
private data class RawBackupDayKind(
    val date: String,
    val kind: DayKind,
)

@Serializable
private data class RawBackupDietBreak(
    val startDate: String,
    val plannedDays: Int = 7,
    val endDate: String? = null,
    val preBreakKcal: Int = 2_000,
    val reason: String? = null,
)

@Serializable
private data class RawBackupPhase(
    val id: String,
    val kind: PhaseKind,
    val strategy: PhaseStrategy,
    val startDate: String,
    val endDate: String? = null,
    val startWeightKg: Double? = null,
    val endWeightKg: Double? = null,
    val targetWeightKg: Double? = null,
    val plannedWeeks: Int? = null,
    val startRatePct: Double = 0.0,
    val endRatePct: Double = 0.0,
    val bandPct: Double? = null,
    val startTdeeKcal: Int? = null,
    val endTdeeKcal: Int? = null,
    val maxProgressRatio: Double = 0.0,
    val scheduledBreakEveryWeeks: Int? = null,
    val scheduledBreakWeeks: Int? = null,
    val dietBreaks: List<RawBackupDietBreak> = emptyList(),
    val avgAdherencePct: Int? = null,
    val avgKcal: Int? = null,
    val closeReason: PhaseCloseReason? = null,
) {
    fun toSync() =
        SyncPhase(
            id = id,
            kind = kind,
            strategy = strategy,
            startDate = startDate,
            endDate = endDate,
            startWeightKg = startWeightKg,
            endWeightKg = endWeightKg,
            targetWeightKg = targetWeightKg,
            plannedWeeks = plannedWeeks,
            startRatePct = startRatePct,
            endRatePct = endRatePct,
            bandPct = bandPct,
            startTdeeKcal = startTdeeKcal,
            endTdeeKcal = endTdeeKcal,
            maxProgressRatio = maxProgressRatio,
            scheduledBreakEveryWeeks = scheduledBreakEveryWeeks,
            scheduledBreakWeeks = scheduledBreakWeeks,
            dietBreaks = dietBreaks.map { SyncDietBreak(it.startDate, it.plannedDays, it.endDate, it.preBreakKcal, it.reason) },
            avgAdherencePct = avgAdherencePct,
            avgKcal = avgKcal,
            closeReason = closeReason,
        )
}

@Serializable
private data class RawBackupBiofeedback(
    val energy: SignalLevel? = null,
    val sleep: SignalLevel? = null,
    val hunger: SignalLevel? = null,
    val training: SignalLevel? = null,
    val cycle: CycleStatus? = null,
)

@Serializable
private data class RawBackupGuardrail(
    val kind: GuardrailKind,
    val level: GuardrailLevel,
)

@Serializable
private data class RawBackupCheckIn(
    val id: String,
    val date: String,
    val phaseId: String? = null,
    val trendWeightKg: Double? = null,
    val estimatedTdeeKcal: Int? = null,
    val previousKcal: Int = 0,
    val proposedKcal: Int = 0,
    val appliedKcal: Int = 0,
    val appliedProteinG: Int = 0,
    val appliedCarbsG: Int = 0,
    val appliedFatG: Int = 0,
    val decision: CheckInDecision,
    val biofeedback: RawBackupBiofeedback = RawBackupBiofeedback(),
    val guardrails: List<RawBackupGuardrail> = emptyList(),
) {
    fun toSync() =
        SyncCheckInLog(
            id = id,
            date = date,
            phaseId = phaseId,
            trendWeightKg = trendWeightKg,
            estimatedTdeeKcal = estimatedTdeeKcal,
            previousKcal = previousKcal,
            proposedKcal = proposedKcal,
            appliedKcal = appliedKcal,
            appliedProteinG = appliedProteinG,
            appliedCarbsG = appliedCarbsG,
            appliedFatG = appliedFatG,
            decision = decision,
            energy = biofeedback.energy,
            sleep = biofeedback.sleep,
            hunger = biofeedback.hunger,
            training = biofeedback.training,
            cycle = biofeedback.cycle,
            guardrails = guardrails.map { SyncGuardrailSnapshot(it.kind, it.level) },
        )
}
