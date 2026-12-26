package dev.antomanc.kateki.core.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert
import dev.antomanc.kateki.core.data.health.HealthRecordKind
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.Flow

/** A numeric projection for the charts. No photos, free text, clarification or nutrient JSON. */
data class IntakeRow(
    val dateKey: String,
    val mealId: Long,
    val grams: Double,
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
)

@Dao
interface MealDao {
    @Query(
        """SELECT m.date_key AS dateKey, m.id AS mealId, i.grams, i.kcal_per_100g AS kcal,
                  i.protein_per_100g AS protein, i.carbs_per_100g AS carbs, i.fat_per_100g AS fat
           FROM meals m JOIN meal_items i ON i.meal_id = m.id
           WHERE m.date_key BETWEEN :fromKey AND :toKey AND m.status = 'READY'
           ORDER BY m.date_key, m.id, i.position""",
    )
    fun observeIntakes(fromKey: String, toKey: String): Flow<List<IntakeRow>>

    @Transaction
    @Query("SELECT * FROM meals WHERE date_key = :dateKey ORDER BY timestamp_ms, id")
    fun observeDay(dateKey: String): Flow<List<MealWithItems>>

    @Transaction
    @Query("SELECT * FROM meals WHERE date_key BETWEEN :fromKey AND :toKey ORDER BY date_key, timestamp_ms, id")
    fun observeRange(
        fromKey: String,
        toKey: String,
    ): Flow<List<MealWithItems>>

    // Rank ids only. Load nutrient JSON once per distinct food, never once per diary entry.
    @Query(
        """SELECT i.* FROM meal_items i JOIN (
               SELECT r.id, m.date_key, m.timestamp_ms,
                      ROW_NUMBER() OVER (
                          PARTITION BY COALESCE(r.food_db_id, r.name), r.name COLLATE NOCASE, r.weight_state
                          ORDER BY m.date_key DESC, m.timestamp_ms DESC, m.id DESC, r.position
                      ) AS row_num
               FROM meals m JOIN meal_items r ON r.meal_id = m.id
               WHERE m.status = 'READY' AND m.date_key <= :through
           ) h ON h.id = i.id WHERE h.row_num = 1
           ORDER BY h.date_key DESC, h.timestamp_ms DESC, i.meal_id DESC, i.position
           LIMIT 300""",
    )
    fun observeFoodHistory(through: String): Flow<List<MealItemEntity>>

    @Query("SELECT DISTINCT date_key FROM meals WHERE date_key BETWEEN :fromKey AND :toKey AND status = 'READY'")
    fun observeLoggedDates(fromKey: String, toKey: String): Flow<List<String>>

    @Transaction
    @Query("SELECT * FROM meals WHERE id = :id")
    suspend fun find(id: Long): MealWithItems?

    @Upsert
    suspend fun upsertMeal(meal: MealEntity)

    @Query("DELETE FROM meal_items WHERE meal_id = :mealId")
    suspend fun deleteItems(mealId: Long)

    @Insert
    suspend fun insertItems(items: List<MealItemEntity>)

    @Query("DELETE FROM meals WHERE id = :id")
    suspend fun delete(id: Long)

    @Transaction
    @Query("SELECT * FROM meals WHERE status = :status ORDER BY timestamp_ms, id")
    suspend fun withStatus(status: MealStatus): List<MealWithItems>
}

@Dao
interface PresetDao {
    @Query("SELECT * FROM food_presets ORDER BY usage_count DESC, last_used_ms DESC, id")
    fun observeAll(): Flow<List<FoodPresetEntity>>

    @Query("SELECT * FROM food_presets WHERE id = :id")
    suspend fun find(id: Long): FoodPresetEntity?

    @Query("DELETE FROM food_presets WHERE alias = :alias COLLATE NOCASE")
    suspend fun deleteByAlias(alias: String)

    @Upsert
    suspend fun upsert(preset: FoodPresetEntity)

    @Query("DELETE FROM food_presets WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE food_presets SET usage_count = usage_count + 1, last_used_ms = :nowMs WHERE id = :id")
    suspend fun recordUse(
        id: Long,
        nowMs: Long,
    )

    @Query("UPDATE food_presets SET alias = :alias WHERE id = :id")
    suspend fun rename(
        id: Long,
        alias: String,
    )
}

@Dao
interface FoodMemoryDao {
    @Query("SELECT * FROM user_food_memory WHERE canonical_key = :key")
    suspend fun find(key: String): FoodMemoryEntity?

    @Query("SELECT * FROM user_food_memory ORDER BY updated_ms DESC LIMIT :limit")
    suspend fun top(limit: Int): List<FoodMemoryEntity>

    @Query("SELECT * FROM user_food_memory ORDER BY updated_ms DESC")
    fun observeAll(): Flow<List<FoodMemoryEntity>>

    @Query("DELETE FROM user_food_memory WHERE canonical_key = :key")
    suspend fun delete(key: String): Int

    @Upsert
    suspend fun upsert(memory: FoodMemoryEntity)
}

/** Whole-table reads and writes for backup, restore and photo cleanup. */
@Dao
interface BackupDao {
    /** Every photo a meal or a usual points to. */
    @Query("SELECT photo_uri FROM meals WHERE photo_uri IS NOT NULL UNION SELECT photo_uri FROM food_presets WHERE photo_uri IS NOT NULL")
    suspend fun photoUris(): List<String>

    @Transaction
    @Query("SELECT * FROM meals ORDER BY timestamp_ms, id")
    suspend fun meals(): List<MealWithItems>

    @Query("SELECT * FROM food_presets ORDER BY id")
    suspend fun presets(): List<FoodPresetEntity>

    @Query("SELECT * FROM user_food_memory ORDER BY id")
    suspend fun memories(): List<FoodMemoryEntity>

    /** Items go with their meals (foreign key cascade). */
    @Query("DELETE FROM meals")
    suspend fun clearMeals()

    @Query("DELETE FROM food_presets")
    suspend fun clearPresets()

    @Query("DELETE FROM user_food_memory")
    suspend fun clearMemories()

    @Insert
    suspend fun insertMeals(meals: List<MealEntity>)

    @Insert
    suspend fun insertItems(items: List<MealItemEntity>)

    @Insert
    suspend fun insertPresets(presets: List<FoodPresetEntity>)

    @Insert
    suspend fun insertMemories(memories: List<FoodMemoryEntity>)

    @Query("SELECT * FROM plan_budgets ORDER BY effective_from")
    suspend fun planBudgets(): List<PlanBudgetEntity>

    @Query("DELETE FROM plan_budgets")
    suspend fun clearPlanBudgets()

    @Insert
    suspend fun insertPlanBudgets(budgets: List<PlanBudgetEntity>)

    @Query("SELECT * FROM day_kinds ORDER BY date_key")
    suspend fun dayKinds(): List<DayKindEntity>

    @Query("DELETE FROM day_kinds")
    suspend fun clearDayKinds()

    @Insert
    suspend fun insertDayKinds(kinds: List<DayKindEntity>)

    @Query("SELECT * FROM weight_logs ORDER BY date_key")
    suspend fun weightLogs(): List<WeightLogEntity>

    @Query("DELETE FROM weight_logs")
    suspend fun clearWeightLogs()

    @Insert
    suspend fun insertWeightLogs(logs: List<WeightLogEntity>)

    @Query("SELECT * FROM phases ORDER BY start_date, id")
    suspend fun phases(): List<PhaseEntity>

    @Query("DELETE FROM phases")
    suspend fun clearPhases()

    @Insert
    suspend fun insertPhases(phases: List<PhaseEntity>)

    @Query("SELECT * FROM check_in_logs ORDER BY date_key, id")
    suspend fun checkInLogs(): List<CheckInLogEntity>

    @Query("DELETE FROM check_in_logs")
    suspend fun clearCheckInLogs()

    @Insert
    suspend fun insertCheckInLogs(logs: List<CheckInLogEntity>)
}

@Dao
interface OffCacheDao {
    @Query("SELECT * FROM off_cache WHERE barcode = :barcode")
    suspend fun find(barcode: String): OffCacheEntity?

    @Upsert
    suspend fun upsert(entry: OffCacheEntity)

    @Query("DELETE FROM off_cache WHERE cached_ms < :cutoffMs AND category != 'label'")
    suspend fun deleteOlderThan(cutoffMs: Long)
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM plan_budgets ORDER BY effective_from")
    fun observeBudgets(): Flow<List<PlanBudgetEntity>>

    @Upsert
    suspend fun upsertBudget(entity: PlanBudgetEntity)

    @Query("SELECT * FROM day_kinds WHERE date_key BETWEEN :fromKey AND :toKey")
    fun observeDayKinds(
        fromKey: String,
        toKey: String,
    ): Flow<List<DayKindEntity>>

    @Upsert
    suspend fun upsertDayKind(entity: DayKindEntity)

    @Query("DELETE FROM day_kinds WHERE date_key = :dateKey")
    suspend fun deleteDayKind(dateKey: String)
}

/** Phases (the active one has no end date) and the weekly check-ins. */
@Dao
interface PhaseDao {
    @Query("SELECT * FROM phases WHERE end_date IS NULL ORDER BY start_date DESC, id DESC LIMIT 1")
    fun observeActive(): Flow<PhaseEntity?>

    @Query("SELECT * FROM phases WHERE end_date IS NOT NULL ORDER BY end_date DESC, start_date DESC, id DESC")
    fun observeHistory(): Flow<List<PhaseEntity>>

    @Query("SELECT * FROM phases ORDER BY start_date, id")
    fun observeAll(): Flow<List<PhaseEntity>>

    @Query("SELECT * FROM phases WHERE end_date IS NULL ORDER BY start_date DESC, id DESC")
    suspend fun active(): List<PhaseEntity>

    @Query("SELECT * FROM phases WHERE id = :id")
    suspend fun find(id: String): PhaseEntity?

    @Upsert
    suspend fun upsert(phase: PhaseEntity)

    @Query("SELECT * FROM check_in_logs ORDER BY date_key DESC, id DESC LIMIT :limit")
    fun observeCheckInLogs(limit: Int): Flow<List<CheckInLogEntity>>

    @Upsert
    suspend fun upsertCheckInLog(log: CheckInLogEntity)
}

@Dao
interface WeightLogDao {
    @Query("SELECT * FROM weight_logs ORDER BY date_key")
    fun observeAll(): Flow<List<WeightLogEntity>>

    @Upsert
    suspend fun upsert(entity: WeightLogEntity)

    @Query("DELETE FROM weight_logs WHERE date_key = :dateKey")
    suspend fun delete(dateKey: String)
}

/** The rows written before nutrients existed (null), for [dev.antomanc.kateki.core.data.nutrition.NutrientBackfill]. */
@Dao
interface NutrientBackfillDao {
    @Query("SELECT * FROM meal_items WHERE nutrients_per_100g IS NULL")
    suspend fun itemsWithoutNutrients(): List<MealItemEntity>

    /** Only while the row is still the one read: null nutrients, same food and state. Returns the rows changed. */
    @Query(
        "UPDATE meal_items SET nutrients_per_100g = :json WHERE id = :id AND nutrients_per_100g IS NULL " +
            "AND food_db_id IS :foodDbId AND weight_state = :weightState",
    )
    suspend fun setItemNutrients(
        id: Long,
        foodDbId: String?,
        weightState: WeightState,
        json: String,
    ): Int

    @Query("SELECT * FROM meals WHERE id IN (:ids)")
    suspend fun meals(ids: List<Long>): List<MealEntity>

    @Query("SELECT * FROM meals WHERE clarification_json IS NOT NULL")
    suspend fun mealsWithClarification(): List<MealEntity>

    /** Only while the question is still the one read, so an answer given meanwhile stays answered. */
    @Query("UPDATE meals SET clarification_json = :json WHERE id = :id AND clarification_json = :read")
    suspend fun setClarification(
        id: Long,
        read: String,
        json: String,
    )

    @Query("SELECT * FROM food_presets")
    suspend fun presets(): List<FoodPresetEntity>

    @Query("UPDATE food_presets SET items_json = :json WHERE id = :id AND items_json = :read")
    suspend fun setPresetItems(
        id: Long,
        read: String,
        json: String,
    )

    @Query("SELECT * FROM user_food_memory")
    suspend fun memories(): List<FoodMemoryEntity>

    @Query("UPDATE user_food_memory SET macros_per_100g_json = :json WHERE id = :id AND macros_per_100g_json = :read")
    suspend fun setMemoryValues(
        id: Long,
        read: String,
        json: String,
    )
}

@Dao
interface HealthPendingDao {
    @Query("INSERT OR IGNORE INTO health_pending (kind, `key`) VALUES (:kind, :key)")
    suspend fun insert(
        kind: HealthRecordKind,
        key: String,
    )

    @Query("DELETE FROM health_pending WHERE kind = :kind AND `key` = :key")
    suspend fun delete(
        kind: HealthRecordKind,
        key: String,
    )

    @Query("SELECT `key` FROM health_pending WHERE kind = :kind ORDER BY `key`")
    suspend fun keys(kind: HealthRecordKind): List<String>

    @Query("DELETE FROM health_pending WHERE kind = :kind")
    suspend fun clear(kind: HealthRecordKind)
}

@Dao
interface SyncReceiptDao {
    @Query("SELECT * FROM sync_receipts WHERE command_id = :commandId")
    suspend fun find(commandId: String): SyncReceiptEntity?

    @Query("SELECT * FROM sync_receipts WHERE uploaded = 0 ORDER BY processed_at")
    suspend fun pendingUpload(): List<SyncReceiptEntity>

    @Upsert
    suspend fun upsert(receipt: SyncReceiptEntity)

    @Query("UPDATE sync_receipts SET uploaded = 1 WHERE command_id IN (:commandIds)")
    suspend fun markUploaded(commandIds: List<String>)

    @Query("DELETE FROM sync_receipts")
    suspend fun clearAll()
}
