package dev.antomanc.kateki.core.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Relation
import dev.antomanc.kateki.core.data.health.HealthRecordKind
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.WeightState

// The schema of SPEC §4.1, v0.2 tables included so later versions add no churn. Two columns go
// beyond it: `meal_items.position` keeps the order the user sees (and restores on undo), and
// `food_presets.photo_uri` lets a usual keep its photo.

@Entity(tableName = "meals", indices = [Index("date_key")])
data class MealEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
    @ColumnInfo(name = "date_key") val dateKey: String,
    val title: String,
    @ColumnInfo(name = "photo_uri") val photoUri: String?,
    @ColumnInfo(name = "raw_input") val rawInput: String?,
    val status: MealStatus,
    @ColumnInfo(name = "error_message") val errorMessage: String?,
    @ColumnInfo(name = "clarification_json") val clarificationJson: String?,
    @ColumnInfo(name = "clarification_resolved") val clarificationResolved: Boolean,
    /** Version 7: nullable sitting id shared by peer entries consumed together on the same day. */
    @ColumnInfo(name = "group_id") val groupId: String? = null,
)

@Entity(
    tableName = "meal_items",
    foreignKeys = [
        ForeignKey(
            entity = MealEntity::class,
            parentColumns = ["id"],
            childColumns = ["meal_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("meal_id")],
)
data class MealItemEntity(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "meal_id") val mealId: Long,
    val position: Int,
    val name: String,
    @ColumnInfo(name = "food_db_id") val foodDbId: String?,
    val grams: Double,
    @ColumnInfo(name = "weight_state") val weightState: WeightState,
    @ColumnInfo(name = "kcal_per_100g") val kcalPer100g: Double,
    @ColumnInfo(name = "protein_per_100g") val proteinPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g") val carbsPer100g: Double,
    @ColumnInfo(name = "fat_per_100g") val fatPer100g: Double,
    @ColumnInfo(name = "is_added_fat") val isAddedFat: Boolean,
    val source: NutritionSource,
    /** JSON of nutrient key to amount per 100 g. Null: not looked up yet (rows from before version 4). */
    @ColumnInfo(name = "nutrients_per_100g") val nutrientsPer100gJson: String?,
)

data class MealWithItems(
    @Embedded val meal: MealEntity,
    @Relation(parentColumns = ["id"], entityColumns = ["meal_id"])
    val items: List<MealItemEntity>,
)

@Entity(tableName = "food_presets")
data class FoodPresetEntity(
    @PrimaryKey val id: Long,
    val alias: String,
    @ColumnInfo(name = "items_json") val itemsJson: String,
    @ColumnInfo(name = "usage_count") val usageCount: Int,
    @ColumnInfo(name = "last_used_ms") val lastUsedMs: Long,
    @ColumnInfo(name = "photo_uri") val photoUri: String?,
)

@Entity(tableName = "user_food_memory", indices = [Index("canonical_key", unique = true)])
data class FoodMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "canonical_key") val canonicalKey: String,
    @ColumnInfo(name = "preferred_name") val preferredName: String,
    @ColumnInfo(name = "typical_grams") val typicalGrams: Double,
    @ColumnInfo(name = "weight_state") val weightState: WeightState,
    @ColumnInfo(name = "food_db_id") val foodDbId: String?,
    @ColumnInfo(name = "macros_per_100g_json") val macrosPer100gJson: String,
    @ColumnInfo(name = "correction_count") val correctionCount: Int,
    @ColumnInfo(name = "updated_ms") val updatedMs: Long,
)

/** v0.2: weight logging. Defined now so the schema does not churn later. */
@Entity(tableName = "weight_logs")
data class WeightLogEntity(
    @PrimaryKey @ColumnInfo(name = "date_key") val dateKey: String,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "timestamp_ms") val timestampMs: Long,
)

/**
 * One version of the plan's daily budget, in force from [effectiveFrom] (an ISO date) until the
 * next one. [trainingDays] holds ISO weekday numbers, comma-separated (`1,3,5`).
 */
@Entity(tableName = "plan_budgets")
data class PlanBudgetEntity(
    @PrimaryKey @ColumnInfo(name = "effective_from") val effectiveFrom: String,
    val kcal: Int,
    @ColumnInfo(name = "protein_g") val proteinG: Int,
    @ColumnInfo(name = "carbs_g") val carbsG: Int,
    @ColumnInfo(name = "fat_g") val fatG: Int,
    @ColumnInfo(name = "training_enabled") val trainingEnabled: Boolean,
    @ColumnInfo(name = "training_days") val trainingDays: String,
    @ColumnInfo(name = "training_bonus_pct") val trainingBonusPct: Int,
    val origin: BudgetOrigin,
)

/** A day the user flipped between training and rest, against the schedule. */
@Entity(tableName = "day_kinds")
data class DayKindEntity(
    @PrimaryKey @ColumnInfo(name = "date_key") val dateKey: String,
    val kind: DayKind,
)

/** Local Open Food Facts barcode cache so repeated scans work instantly and offline. */
@Entity(tableName = "off_cache")
data class OffCacheEntity(
    @PrimaryKey val barcode: String,
    @ColumnInfo(name = "name_en") val nameEn: String,
    @ColumnInfo(name = "name_it") val nameIt: String?,
    val category: String,
    @ColumnInfo(name = "kcal_per_100g") val kcalPer100g: Double,
    @ColumnInfo(name = "protein_per_100g") val proteinPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g") val carbsPer100g: Double,
    @ColumnInfo(name = "fat_per_100g") val fatPer100g: Double,
    /** JSON of nutrient key to amount per 100 g, as the label reports them. */
    @ColumnInfo(name = "nutrients_per_100g") val nutrientsPer100gJson: String,
    @ColumnInfo(name = "serving_grams") val servingGrams: Double?,
    @ColumnInfo(name = "diet_class") val dietClass: DietClass,
    @ColumnInfo(name = "cached_ms") val cachedMs: Long,
)

/** A Health Connect record to bring in line once the service answers again (see `PendingHealthChanges`). */
@Entity(tableName = "health_pending", primaryKeys = ["kind", "key"])
data class HealthPendingEntity(
    val kind: HealthRecordKind,
    val key: String,
)

/**
 * A phase of the plan (version 6). The active one has no [endDate]; closed rows form the archive.
 * Dates are ISO (`YYYY-MM-DD`); [dietBreaksJson] is a JSON list of `DietBreakJson`.
 */
@Entity(tableName = "phases", indices = [Index("start_date"), Index("end_date")])
data class PhaseEntity(
    @PrimaryKey val id: String,
    val kind: PhaseKind,
    val strategy: PhaseStrategy,
    @ColumnInfo(name = "start_date") val startDate: String,
    @ColumnInfo(name = "end_date") val endDate: String?,
    @ColumnInfo(name = "start_weight_kg") val startWeightKg: Double?,
    @ColumnInfo(name = "end_weight_kg") val endWeightKg: Double?,
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double?,
    @ColumnInfo(name = "planned_weeks") val plannedWeeks: Int?,
    @ColumnInfo(name = "start_rate_pct") val startRatePct: Double,
    @ColumnInfo(name = "end_rate_pct") val endRatePct: Double,
    @ColumnInfo(name = "band_pct") val bandPct: Double?,
    @ColumnInfo(name = "start_tdee_kcal") val startTdeeKcal: Int?,
    @ColumnInfo(name = "end_tdee_kcal") val endTdeeKcal: Int?,
    @ColumnInfo(name = "max_progress_ratio") val maxProgressRatio: Double,
    @ColumnInfo(name = "scheduled_break_every_weeks") val scheduledBreakEveryWeeks: Int?,
    @ColumnInfo(name = "scheduled_break_weeks") val scheduledBreakWeeks: Int?,
    @ColumnInfo(name = "diet_breaks_json") val dietBreaksJson: String,
    @ColumnInfo(name = "avg_adherence_pct") val avgAdherencePct: Int?,
    @ColumnInfo(name = "avg_kcal") val avgKcal: Int?,
    @ColumnInfo(name = "close_reason") val closeReason: PhaseCloseReason?,
)

/**
 * One completed weekly check-in (version 6), with the week's biofeedback and the guardrails as
 * they stood ([guardrailsJson], a JSON list of `GuardrailSnapshotJson`).
 */
@Entity(tableName = "check_in_logs", indices = [Index("date_key"), Index("phase_id")])
data class CheckInLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "date_key") val dateKey: String,
    @ColumnInfo(name = "phase_id") val phaseId: String?,
    @ColumnInfo(name = "trend_weight_kg") val trendWeightKg: Double?,
    @ColumnInfo(name = "estimated_tdee_kcal") val estimatedTdeeKcal: Int?,
    @ColumnInfo(name = "previous_kcal") val previousKcal: Int,
    @ColumnInfo(name = "proposed_kcal") val proposedKcal: Int,
    @ColumnInfo(name = "applied_kcal") val appliedKcal: Int,
    @ColumnInfo(name = "applied_protein_g") val appliedProteinG: Int,
    @ColumnInfo(name = "applied_carbs_g") val appliedCarbsG: Int,
    @ColumnInfo(name = "applied_fat_g") val appliedFatG: Int,
    val decision: CheckInDecision,
    val energy: SignalLevel?,
    val sleep: SignalLevel?,
    val hunger: SignalLevel?,
    val training: SignalLevel?,
    val cycle: CycleStatus?,
    @ColumnInfo(name = "guardrails_json") val guardrailsJson: String,
)

/**
 * Processed inbox command receipt from the optional self-hosted MCP sync server (version 9).
 * Persisted atomically with the diary mutation so retries are idempotent and receipts survive restarts.
 */
@Entity(tableName = "sync_receipts")
data class SyncReceiptEntity(
    @PrimaryKey @ColumnInfo(name = "command_id") val commandId: String,
    val status: String,
    @ColumnInfo(name = "resolved_meal_id") val resolvedMealId: String?,
    val message: String?,
    @ColumnInfo(name = "processed_at") val processedAt: String,
    val uploaded: Boolean = false,
)
