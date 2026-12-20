package dev.antomanc.kateki.core.data.backup

import dev.antomanc.kateki.core.data.SupplementJson
import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.DietBreakJson
import dev.antomanc.kateki.core.data.db.GuardrailSnapshotJson
import dev.antomanc.kateki.core.data.db.WeightLogEntity
import dev.antomanc.kateki.core.data.db.toJson
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.data.plan.LegacyTargets
import dev.antomanc.kateki.core.data.toModel
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException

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
    val weightLogs: List<WeightLogBackup> = emptyList(),
    /** Version 3: the plan's dated budgets and the days flipped between training and rest. */
    val planBudgets: List<PlanBudgetBackup> = emptyList(),
    val dayKinds: List<DayKindBackup> = emptyList(),
    /** Versions 1 and 2: per-day target overrides, read as training or rest picks. */
    val dailyTargets: List<DailyTargetBackup> = emptyList(),
    /** Version 6: the active phase and the archive. Older backups have none. */
    val phases: List<PhaseBackup> = emptyList(),
    /** Version 6: the weekly check-ins. Older backups have none. */
    val checkInLogs: List<CheckInLogBackup> = emptyList(),
) {
    /** The plan's numbers, from version 3 fields or converted from the old targets. */
    fun budgets(): List<PlanBudget> =
        if (version >= PLAN_VERSION) planBudgets.map { it.toModel() } else listOf(settings.legacy().budget())

    fun kinds(): List<Pair<String, DayKind>> =
        if (version >= PLAN_VERSION) {
            dayKinds.map { it.date to it.kind }
        } else {
            val legacy = settings.legacy()
            dailyTargets.map { it.date to legacy.kindOf(it.kcal) }
        }

    /** Whether every phase and check-in has dates this version can read, checked before a restore changes anything. */
    fun hasReadableDates(): Boolean =
        try {
            phases.forEach { it.toModel() }
            checkInLogs.forEach { it.toModel() }
            true
        } catch (_: DateTimeParseException) {
            false
        }
}

/** The first backup version with the plan. */
private const val PLAN_VERSION = 3

@Serializable
internal data class SettingsBackup(
    val theme: ThemePreference,
    val diet: DietBackup,
    val ai: AiBackup? = null,
    val knowsItemGestures: Boolean = false,
    val plan: PlanBackup? = null,
    /** Version 5; older backups have none and leave the current supplements alone. */
    val supplements: List<SupplementJson>? = null,
    val agentMemory: Map<String, String> = emptyMap(),
    /** Versions 1 and 2. */
    val targets: TargetsBackup? = null,
    val trainingTargets: TrainingTargetsBackup? = null,
    val goal: GoalBackup? = null,
) {
    fun applyTo(current: UserSettings) =
        current.copy(
            theme = theme,
            agentMemory = agentMemory,
            diet = DietPreferences(diet.profile, diet.notes.replace('\n', ' ')),
            ai = ai?.let { AiConfig(it.provider, it.model, it.baseUrl, it.fastModel) },
            knowsItemGestures = knowsItemGestures || current.knowsItemGestures,
            onboardingDone = true,
            supplements = supplements?.mapNotNull { it.toModel() } ?: current.supplements,
            plan =
                plan?.toModel() ?: legacy().applyTo(PlanSettings(proteinPerKg = goal?.proteinPerKg ?: PlanSettings.DEFAULT_PROTEIN_PER_KG)),
        )

    fun legacy(): LegacyTargets {
        val base = LegacyTargets()
        return LegacyTargets(
            rest = targets?.toModel() ?: base.rest,
            trainingEnabled = trainingTargets?.enabled ?: false,
            training = trainingTargets?.training?.toModel() ?: base.training,
            trainingDays = trainingTargets?.trainingDays?.toSet() ?: base.trainingDays,
            goalMode = goal?.mode,
            goalRateKg = goal?.weeklyRateKg ?: 0.0,
        )
    }
}

@Serializable
internal data class PlanBackup(
    val mode: PlanMode = PlanMode.MANUAL,
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Int? = null,
    val activity: ActivityLevel? = null,
    val direction: GoalDirection = GoalDirection.MAINTAIN,
    val weeklyRatePct: Double = PlanGoal.DEFAULT_RATE_PCT,
    val targetWeightKg: Double? = null,
    val proteinPerKg: Double = PlanSettings.DEFAULT_PROTEIN_PER_KG,
    val macroStyle: MacroStyle = MacroStyle.BALANCED,
    val customFat: Boolean = false,
    val checkInDay: Int = 1,
    val lastCheckIn: String? = null,
    /** Version 6. */
    val experience: TrainingExperience? = null,
    val bodyFatPct: Double? = null,
    val autoMacros: Boolean = true,
    val dismissedGuardrails: Map<String, Int> = emptyMap(),
    val intakeReviews: Map<String, IntakeReview> = emptyMap(),
) {
    fun toModel() =
        PlanSettings(
            mode = mode,
            profile = BodyProfile(sex, birthYear, heightCm, activity, experience, bodyFatPct),
            goal = PlanGoal(direction, weeklyRatePct, targetWeightKg),
            proteinPerKg = proteinPerKg,
            macroStyle = macroStyle,
            customFat = customFat,
            checkInDay = DayOfWeek.entries.getOrNull(checkInDay - 1) ?: DayOfWeek.MONDAY,
            lastCheckIn = lastCheckIn?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            autoMacros = autoMacros,
            dismissedGuardrails = dismissedGuardrails,
            intakeReviews = intakeReviews,
        )
}

internal fun PlanSettings.toBackup() =
    PlanBackup(
        mode = mode,
        sex = profile.sex,
        birthYear = profile.birthYear,
        heightCm = profile.heightCm,
        activity = profile.activity,
        direction = goal.direction,
        weeklyRatePct = goal.weeklyRatePct,
        targetWeightKg = goal.targetWeightKg,
        proteinPerKg = proteinPerKg,
        macroStyle = macroStyle,
        customFat = customFat,
        checkInDay = checkInDay.value,
        lastCheckIn = lastCheckIn?.toString(),
        experience = profile.experience,
        bodyFatPct = profile.bodyFatPct,
        autoMacros = autoMacros,
        dismissedGuardrails = dismissedGuardrails,
        intakeReviews = intakeReviews,
    )

@Serializable
internal data class PhaseBackup(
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
    val dietBreaks: List<DietBreakJson> = emptyList(),
    val avgAdherencePct: Int? = null,
    val avgKcal: Int? = null,
    val closeReason: PhaseCloseReason? = null,
) {
    fun toModel() =
        Phase(
            id = id,
            kind = kind,
            strategy = strategy,
            startDate = LocalDate.parse(startDate),
            endDate = endDate?.let(LocalDate::parse),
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
            dietBreaks = dietBreaks.map { it.toModel() },
            avgAdherencePct = avgAdherencePct,
            avgKcal = avgKcal,
            closeReason = closeReason,
        )
}

internal fun Phase.toBackup() =
    PhaseBackup(
        id = id,
        kind = kind,
        strategy = strategy,
        startDate = startDate.toString(),
        endDate = endDate?.toString(),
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
        dietBreaks = dietBreaks.map { it.toJson() },
        avgAdherencePct = avgAdherencePct,
        avgKcal = avgKcal,
        closeReason = closeReason,
    )

/** The check-in's answers; a skipped one is null. */
@Serializable
internal data class BiofeedbackBackup(
    val energy: SignalLevel? = null,
    val sleep: SignalLevel? = null,
    val hunger: SignalLevel? = null,
    val training: SignalLevel? = null,
    val cycle: CycleStatus? = null,
)

@Serializable
internal data class CheckInLogBackup(
    val id: String,
    val date: String,
    val phaseId: String? = null,
    val trendWeightKg: Double? = null,
    val estimatedTdeeKcal: Int? = null,
    val previousKcal: Int,
    val proposedKcal: Int,
    val appliedKcal: Int,
    val appliedProteinG: Int,
    val appliedCarbsG: Int,
    val appliedFatG: Int,
    val decision: CheckInDecision,
    val biofeedback: BiofeedbackBackup = BiofeedbackBackup(),
    val guardrails: List<GuardrailSnapshotJson> = emptyList(),
) {
    fun toModel() =
        WeeklyCheckInLog(
            id = id,
            date = LocalDate.parse(date),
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
            biofeedback = with(biofeedback) { Biofeedback(energy, sleep, hunger, training, cycle) },
            guardrails = guardrails.mapNotNull { it.toModel() },
        )
}

internal fun WeeklyCheckInLog.toBackup() =
    CheckInLogBackup(
        id = id,
        date = date.toString(),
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
        biofeedback = with(biofeedback) { BiofeedbackBackup(energy, sleep, hunger, training, cycle) },
        guardrails = guardrails.map { it.toJson() },
    )

@Serializable
internal data class PlanBudgetBackup(
    val effectiveFrom: String,
    val average: TargetsBackup,
    val trainingEnabled: Boolean = false,
    val trainingDays: List<Int> = emptyList(),
    val trainingBonusPct: Int = TrainingSplit.DEFAULT_BONUS_PCT,
    val origin: BudgetOrigin = BudgetOrigin.MANUAL,
) {
    fun toModel() =
        PlanBudget(
            effectiveFrom = LocalDate.parse(effectiveFrom),
            average = average.toModel(),
            training =
                TrainingSplit(
                    trainingEnabled,
                    trainingDays.mapNotNull { DayOfWeek.entries.getOrNull(it - 1) }.toSet(),
                    trainingBonusPct,
                ),
            origin = origin,
        )
}

internal fun PlanBudget.toBackup() =
    PlanBudgetBackup(
        effectiveFrom = effectiveFrom.toString(),
        average = TargetsBackup(average.kcal, average.protein, average.carbs, average.fat),
        trainingEnabled = training.enabled,
        trainingDays = training.days.map { it.value }.sorted(),
        trainingBonusPct = training.bonusPct,
        origin = origin,
    )

@Serializable
internal data class DayKindBackup(
    val date: String,
    val kind: DayKind,
)

@Serializable
internal data class GoalBackup(
    val mode: String? = null,
    val weeklyRateKg: Double = 0.0,
    val proteinPerKg: Double = PlanSettings.DEFAULT_PROTEIN_PER_KG,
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

/** Monday, Wednesday and Friday, the old default. */
private val LegacyTrainingDays = listOf(1, 3, 5)

@Serializable
internal data class TrainingTargetsBackup(
    val enabled: Boolean = false,
    val training: TargetsBackup,
    val trainingDays: List<Int> = LegacyTrainingDays,
)

@Serializable
internal data class DailyTargetBackup(
    val date: String,
    val kcal: Int,
    val protein: Int = 0,
    val carbs: Int = 0,
    val fat: Int = 0,
)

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
) {
    fun toModel() = Targets(kcal, protein, carbs, fat)
}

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
    /** Version 7: optional sitting id linking peer entries consumed together. */
    val groupId: String? = null,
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
    /** Version 4: nutrient key to amount per 100 g. Null in older backups; the backfill fills it. */
    val nutrients: Map<String, Double>? = null,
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
    /** Version 4: nutrient key to amount per 100 g. Null in older backups; the backfill fills it. */
    val nutrients: Map<String, Double>? = null,
)
