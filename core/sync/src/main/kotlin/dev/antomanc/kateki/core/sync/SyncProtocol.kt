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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shared JSON codec for the Snapshot + Inbox sync protocol. */
val SyncJson: Json =
    Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        classDiscriminator = "type"
    }

const val SYNC_SCHEMA_VERSION = 1

/**
 * Clean, versioned nutrition snapshot exported by the Android device (source of truth).
 * Excludes local photo URIs, raw user prompts, API keys, AI endpoint URLs, Health Connect /
 * AppFunctions toggles, and sync credentials.
 */
@Serializable
data class SyncSnapshotV1(
    val schemaVersion: Int = SYNC_SCHEMA_VERSION,
    val deviceId: String,
    val syncEpoch: String,
    val snapshotRevision: Long,
    val capturedAt: String,
    val zoneId: String,
    val settings: SyncSettings,
    val meals: List<SyncMeal> = emptyList(),
    val presets: List<SyncPreset> = emptyList(),
    val foodMemory: List<SyncFoodMemory> = emptyList(),
    val weightLogs: List<SyncWeightLog> = emptyList(),
    val planBudgets: List<SyncPlanBudget> = emptyList(),
    val dayKinds: List<SyncDayKind> = emptyList(),
    val phases: List<SyncPhase> = emptyList(),
    val checkInLogs: List<SyncCheckInLog> = emptyList(),
    val agentMemory: Map<String, String> = emptyMap(),
    val capabilities: Set<String> = emptySet(),
)

@Serializable
data class SyncSettings(
    val dietProfile: DietaryProfile = DietaryProfile.OMNIVORE,
    val dietNotes: String = "",
    val plan: SyncPlanSettings = SyncPlanSettings(),
    val supplements: List<SyncSupplement> = emptyList(),
)

@Serializable
data class SyncPlanSettings(
    val mode: PlanMode = PlanMode.MANUAL,
    val sex: Sex? = null,
    val birthYear: Int? = null,
    val heightCm: Int? = null,
    val activity: ActivityLevel? = null,
    val experience: TrainingExperience? = null,
    val bodyFatPct: Double? = null,
    val goalDirection: GoalDirection = GoalDirection.MAINTAIN,
    val weeklyRatePct: Double = 0.5,
    val targetWeightKg: Double? = null,
    val proteinPerKg: Double = 1.8,
    val macroStyle: MacroStyle = MacroStyle.BALANCED,
    val customFat: Boolean = false,
    val checkInDay: Int = 1,
    val lastCheckIn: String? = null,
    val autoMacros: Boolean = true,
    val dismissedGuardrails: Map<String, Int> = emptyMap(),
    val intakeReviews: Map<String, IntakeReview> = emptyMap(),
)

@Serializable
data class SyncSupplement(
    val id: String,
    val name: String,
    val doses: Map<String, Double>,
    val days: List<Int> = emptyList(),
    val since: String,
    val until: String? = null,
)

@Serializable
data class SyncMeal(
    val id: String,
    val date: String,
    val time: String,
    val title: String,
    val status: MealStatus,
    val groupId: String? = null,
    val items: List<SyncMealItem> = emptyList(),
    val fingerprint: String = "",
)

@Serializable
data class SyncMealItem(
    val foodKey: String,
    val name: String,
    val grams: Double,
    val weightState: WeightState,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val isAddedFat: Boolean = false,
    val source: NutritionSource,
    val nutrientsPer100g: Map<String, Double> = emptyMap(),
)

@Serializable
data class SyncPreset(
    val id: String,
    val name: String,
    val items: List<SyncMealItem>,
)

@Serializable
data class SyncFoodMemory(
    val canonicalKey: String,
    val preferredName: String,
    val typicalGrams: Double,
    val weightState: WeightState,
    val foodDbId: String? = null,
    val kcalPer100g: Double,
    val proteinPer100g: Double,
    val carbsPer100g: Double,
    val fatPer100g: Double,
    val nutrientsPer100g: Map<String, Double> = emptyMap(),
    val correctionCount: Int = 0,
    val updatedMs: Long = 0L,
)

@Serializable
data class SyncWeightLog(
    val date: String,
    val weightKg: Double,
    val timestampMs: Long = 0L,
)

@Serializable
data class SyncPlanBudget(
    val effectiveFrom: String,
    val kcal: Int,
    val protein: Int,
    val carbs: Int,
    val fat: Int,
    val trainingEnabled: Boolean = false,
    val trainingDays: List<Int> = emptyList(),
    val trainingBonusPct: Int = 15,
    val origin: BudgetOrigin = BudgetOrigin.SETUP,
)

@Serializable
data class SyncDayKind(
    val date: String,
    val kind: DayKind,
)

@Serializable
data class SyncDietBreak(
    val startDate: String,
    val plannedDays: Int,
    val endDate: String? = null,
    val preBreakKcal: Int,
    val reason: String? = null,
)

@Serializable
data class SyncPhase(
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
    val dietBreaks: List<SyncDietBreak> = emptyList(),
    val avgAdherencePct: Int? = null,
    val avgKcal: Int? = null,
    val closeReason: PhaseCloseReason? = null,
)

@Serializable
data class SyncGuardrailSnapshot(
    val kind: GuardrailKind,
    val level: GuardrailLevel,
)

@Serializable
data class SyncCheckInLog(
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
    val energy: SignalLevel? = null,
    val sleep: SignalLevel? = null,
    val hunger: SignalLevel? = null,
    val training: SignalLevel? = null,
    val cycle: CycleStatus? = null,
    val guardrails: List<SyncGuardrailSnapshot> = emptyList(),
)

/** Payload describing a READY meal to create or replace via the inbox. */
@Serializable
data class SyncMealDraft(
    val date: String,
    val time: String,
    val title: String,
    val groupId: String? = null,
    val items: List<SyncMealItem>,
)

/** Identifies a meal targeted by [SyncCommand.ReplaceMeal] or [SyncCommand.DeleteMeal]. */
@Serializable
sealed interface SyncMealTarget {
    /** Targets an un-synced meal still represented by a previous inbox command. */
    @Serializable
    @SerialName("pending_command")
    data class PendingCommand(
        val commandId: String,
        val expectedFingerprint: String = "",
    ) : SyncMealTarget

    /** Targets a READY meal already confirmed on the phone, guarded by date + fingerprint. */
    @Serializable
    @SerialName("synced_meal")
    data class SyncedMeal(
        val mealId: String,
        val expectedDate: String,
        val expectedFingerprint: String,
    ) : SyncMealTarget
}

/** Immutable command written to the server inbox by MCP tools and replayed idempotently on Android. */
@Serializable
sealed interface SyncCommand {
    val commandId: String
    val syncEpoch: String
    val createdAt: String
    val idempotencyKey: String?

    @Serializable
    @SerialName("memory")
    data class Memory(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val key: String,
        val expected: String?,
        val value: String?,
    ) : SyncCommand

    @Serializable
    @SerialName("queue_meal")
    data class QueueMeal(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val meal: SyncMealDraft,
    ) : SyncCommand

    @Serializable
    @SerialName("replace_meal")
    data class ReplaceMeal(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val target: SyncMealTarget,
        val replacement: SyncMealDraft,
        val original: SyncMealDraft? = null,
    ) : SyncCommand

    @Serializable
    @SerialName("meal_batch")
    data class MealBatch(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val changes: List<SyncCommand>,
    ) : SyncCommand

    @Serializable
    @SerialName("delete_meal")
    data class DeleteMeal(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val target: SyncMealTarget,
    ) : SyncCommand

    @Serializable
    @SerialName("set_day_kind")
    data class SetDayKind(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val date: String,
        val kind: DayKind,
    ) : SyncCommand

    @Serializable
    @SerialName("queue_weight")
    data class QueueWeight(
        override val commandId: String,
        override val syncEpoch: String,
        override val createdAt: String,
        override val idempotencyKey: String? = null,
        val date: String,
        val weightKg: Double,
        val measuredAtMs: Long,
    ) : SyncCommand
}

@Serializable
enum class SyncReceiptStatus {
    APPLIED,
    REJECTED,
    CONFLICT,
}

/** Terminal processing result recorded atomically on the phone and uploaded with the next snapshot. */
@Serializable
data class SyncReceipt(
    val commandId: String,
    val status: SyncReceiptStatus,
    val resolvedMealId: String? = null,
    val message: String? = null,
    val processedAt: String,
)

/** Atomic phone -> server upload combining the latest snapshot with command receipts. */
@Serializable
data class SyncSnapshotUpload(
    val snapshot: SyncSnapshotV1,
    val receipts: List<SyncReceipt> = emptyList(),
)

/** Server acknowledgement returned by `PUT /sync/snapshot`. */
@Serializable
data class SyncSnapshotAckResponse(
    val acceptedRevision: Long,
    val syncEpoch: String,
    val pendingCommands: Int,
    val activity: List<AgentActivity> = emptyList(),
    val savedProducts: Map<String, String> = emptyMap(),
)

@Serializable
data class AgentActivity(
    val id: String,
    val createdAt: String,
    val status: String,
    val title: String,
    val canUndo: Boolean,
    val phone: String? = null,
    val proposal: String? = null,
)

/** Server response returned by `GET /sync/inbox`. */
@Serializable
data class SyncInboxResponse(
    val syncEpoch: String,
    val commands: List<SyncCommand>,
)
