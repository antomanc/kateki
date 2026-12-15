package dev.antomanc.kateki.core.data.db

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import dev.antomanc.kateki.core.data.plan.LegacyTargets
import dev.antomanc.kateki.core.data.plan.toEntity
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        MealEntity::class,
        MealItemEntity::class,
        FoodPresetEntity::class,
        FoodMemoryEntity::class,
        WeightLogEntity::class,
        PlanBudgetEntity::class,
        DayKindEntity::class,
        OffCacheEntity::class,
        HealthPendingEntity::class,
        PhaseEntity::class,
        CheckInLogEntity::class,
        SyncReceiptEntity::class,
    ],
    version = 9,
)
abstract class KatekiDatabase : RoomDatabase() {
    abstract fun meals(): MealDao

    abstract fun presets(): PresetDao

    abstract fun foodMemory(): FoodMemoryDao

    abstract fun backup(): BackupDao

    abstract fun offCache(): OffCacheDao

    abstract fun plan(): PlanDao

    abstract fun weightLogs(): WeightLogDao

    abstract fun nutrientBackfill(): NutrientBackfillDao

    abstract fun healthPending(): HealthPendingDao

    abstract fun phases(): PhaseDao

    abstract fun syncReceipts(): SyncReceiptDao

    companion object {
        const val FILE_NAME = "kateki.db"

        val MIGRATION_1_2: Migration =
            object : Migration(1, 2) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `off_cache` (
                            `barcode` TEXT NOT NULL,
                            `name_en` TEXT NOT NULL,
                            `name_it` TEXT,
                            `category` TEXT NOT NULL,
                            `kcal_per_100g` REAL NOT NULL,
                            `protein_per_100g` REAL NOT NULL,
                            `carbs_per_100g` REAL NOT NULL,
                            `fat_per_100g` REAL NOT NULL,
                            `fiber_per_100g` REAL,
                            `serving_grams` REAL,
                            `diet_class` TEXT NOT NULL,
                            `cached_ms` INTEGER NOT NULL,
                            PRIMARY KEY(`barcode`)
                        )
                        """.trimIndent(),
                    )
                }
            }

        /**
         * Version 3 replaces the per-day target overrides with the plan: [legacy] reads the
         * targets the user had (from the preferences), which become the first budget, and each
         * old override becomes a training or rest pick for its day.
         */
        fun migration2To3(legacy: suspend () -> LegacyTargets): Migration =
            object : Migration(startVersion = 2, endVersion = 3) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `plan_budgets` (
                            `effective_from` TEXT NOT NULL,
                            `kcal` INTEGER NOT NULL,
                            `protein_g` INTEGER NOT NULL,
                            `carbs_g` INTEGER NOT NULL,
                            `fat_g` INTEGER NOT NULL,
                            `training_enabled` INTEGER NOT NULL,
                            `training_days` TEXT NOT NULL,
                            `training_bonus_pct` INTEGER NOT NULL,
                            `origin` TEXT NOT NULL,
                            PRIMARY KEY(`effective_from`)
                        )
                        """.trimIndent(),
                    )
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `day_kinds` (`date_key` TEXT NOT NULL, `kind` TEXT NOT NULL, PRIMARY KEY(`date_key`))",
                    )
                    val old = legacy()
                    val budget = old.budget().toEntity()
                    connection
                        .prepare(
                            "INSERT INTO plan_budgets (effective_from, kcal, protein_g, carbs_g, fat_g, training_enabled, " +
                                "training_days, training_bonus_pct, origin) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        ).use { insert ->
                            val numbers = listOf(budget.kcal, budget.proteinG, budget.carbsG, budget.fatG)
                            val columns =
                                listOf<Any>(budget.effectiveFrom) + numbers + budget.trainingEnabled +
                                    listOf(budget.trainingDays, budget.trainingBonusPct, budget.origin.name)
                            columns.forEachIndexed { index, value ->
                                when (value) {
                                    is String -> insert.bindText(index + 1, value)
                                    is Int -> insert.bindLong(index + 1, value.toLong())
                                    is Boolean -> insert.bindBoolean(index + 1, value)
                                }
                            }
                            insert.step()
                        }
                    val overrides = mutableListOf<Pair<String, Int>>()
                    connection.prepare("SELECT date_key, kcal FROM daily_targets").use { query ->
                        while (query.step()) overrides += query.getText(0) to query.getInt(1)
                    }
                    connection.prepare("INSERT INTO day_kinds (date_key, kind) VALUES (?, ?)").use { insert ->
                        overrides.forEach { (dateKey, kcal) ->
                            insert.bindText(1, dateKey)
                            insert.bindText(2, old.kindOf(kcal).name)
                            insert.step()
                            insert.reset()
                        }
                    }
                    connection.execSQL("DROP TABLE IF EXISTS `daily_targets`")
                }
            }

        /**
         * Version 4 adds nutrients beyond the macros. Existing items get none yet (null, filled by
         * the backfill from the nutrition core), and the barcode cache moves its fibre into the
         * same JSON shape.
         */
        val MIGRATION_3_4: Migration =
            object : Migration(3, 4) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE `meal_items` ADD COLUMN `nutrients_per_100g` TEXT")
                    connection.execSQL(
                        """
                        CREATE TABLE `off_cache_new` (
                            `barcode` TEXT NOT NULL,
                            `name_en` TEXT NOT NULL,
                            `name_it` TEXT,
                            `category` TEXT NOT NULL,
                            `kcal_per_100g` REAL NOT NULL,
                            `protein_per_100g` REAL NOT NULL,
                            `carbs_per_100g` REAL NOT NULL,
                            `fat_per_100g` REAL NOT NULL,
                            `nutrients_per_100g` TEXT NOT NULL,
                            `serving_grams` REAL,
                            `diet_class` TEXT NOT NULL,
                            `cached_ms` INTEGER NOT NULL,
                            PRIMARY KEY(`barcode`)
                        )
                        """.trimIndent(),
                    )
                    connection.execSQL(
                        """
                        INSERT INTO `off_cache_new` SELECT `barcode`, `name_en`, `name_it`, `category`, `kcal_per_100g`,
                            `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`,
                            CASE WHEN `fiber_per_100g` IS NULL THEN '{}' ELSE json_object('fiber', `fiber_per_100g`) END,
                            `serving_grams`, `diet_class`, `cached_ms`
                        FROM `off_cache`
                        """.trimIndent(),
                    )
                    connection.execSQL("DROP TABLE `off_cache`")
                    connection.execSQL("ALTER TABLE `off_cache_new` RENAME TO `off_cache`")
                }
            }

        /** Version 5 keeps the Health Connect changes that failed while the service was down, to retry them. */
        val MIGRATION_4_5: Migration =
            object : Migration(4, 5) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        "CREATE TABLE IF NOT EXISTS `health_pending` " +
                            "(`kind` TEXT NOT NULL, `key` TEXT NOT NULL, PRIMARY KEY(`kind`, `key`))",
                    )
                }
            }

        /** Version 6 adds the phases (one active, the rest archived) and the weekly check-ins, both starting empty. */
        val MIGRATION_5_6: Migration =
            object : Migration(5, 6) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `phases` (
                            `id` TEXT NOT NULL,
                            `kind` TEXT NOT NULL,
                            `strategy` TEXT NOT NULL,
                            `start_date` TEXT NOT NULL,
                            `end_date` TEXT,
                            `start_weight_kg` REAL,
                            `end_weight_kg` REAL,
                            `target_weight_kg` REAL,
                            `planned_weeks` INTEGER,
                            `start_rate_pct` REAL NOT NULL,
                            `end_rate_pct` REAL NOT NULL,
                            `band_pct` REAL,
                            `start_tdee_kcal` INTEGER,
                            `end_tdee_kcal` INTEGER,
                            `max_progress_ratio` REAL NOT NULL,
                            `scheduled_break_every_weeks` INTEGER,
                            `scheduled_break_weeks` INTEGER,
                            `diet_breaks_json` TEXT NOT NULL,
                            `avg_adherence_pct` INTEGER,
                            `avg_kcal` INTEGER,
                            `close_reason` TEXT,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent(),
                    )
                    connection.execSQL("CREATE INDEX IF NOT EXISTS `index_phases_start_date` ON `phases` (`start_date`)")
                    connection.execSQL("CREATE INDEX IF NOT EXISTS `index_phases_end_date` ON `phases` (`end_date`)")
                    connection.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `check_in_logs` (
                            `id` TEXT NOT NULL,
                            `date_key` TEXT NOT NULL,
                            `phase_id` TEXT,
                            `trend_weight_kg` REAL,
                            `estimated_tdee_kcal` INTEGER,
                            `previous_kcal` INTEGER NOT NULL,
                            `proposed_kcal` INTEGER NOT NULL,
                            `applied_kcal` INTEGER NOT NULL,
                            `applied_protein_g` INTEGER NOT NULL,
                            `applied_carbs_g` INTEGER NOT NULL,
                            `applied_fat_g` INTEGER NOT NULL,
                            `decision` TEXT NOT NULL,
                            `energy` TEXT,
                            `sleep` TEXT,
                            `hunger` TEXT,
                            `training` TEXT,
                            `cycle` TEXT,
                            `guardrails_json` TEXT NOT NULL,
                            PRIMARY KEY(`id`)
                        )
                        """.trimIndent(),
                    )
                    connection.execSQL("CREATE INDEX IF NOT EXISTS `index_check_in_logs_date_key` ON `check_in_logs` (`date_key`)")
                    connection.execSQL("CREATE INDEX IF NOT EXISTS `index_check_in_logs_phase_id` ON `check_in_logs` (`phase_id`)")
                }
            }

        /** Version 7 links peer meal entries consumed in the same sitting via a nullable `group_id`. */
        val MIGRATION_6_7: Migration =
            object : Migration(6, 7) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("ALTER TABLE `meals` ADD COLUMN `group_id` TEXT")
                }
            }

        /** Version 8 drops legacy ruler/removal portion rows, keeping only scanned/labeled products (`off_*`). */
        val MIGRATION_7_8: Migration =
            object : Migration(7, 8) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("DELETE FROM `user_food_memory` WHERE `canonical_key` NOT LIKE 'off_%'")
                }
            }

        /** Version 9 adds `sync_receipts` for idempotent replay of optional self-hosted MCP inbox commands. */
        val MIGRATION_8_9: Migration =
            object : Migration(8, 9) {
                override suspend fun migrate(connection: SQLiteConnection) {
                    connection.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `sync_receipts` (
                            `command_id` TEXT NOT NULL,
                            `status` TEXT NOT NULL,
                            `resolved_meal_id` TEXT,
                            `message` TEXT,
                            `processed_at` TEXT NOT NULL,
                            `uploaded` INTEGER NOT NULL,
                            PRIMARY KEY(`command_id`)
                        )
                        """.trimIndent(),
                    )
                }
            }

        /** The app's database, on the bundled SQLite so every device runs the same engine. */
        fun open(
            context: Context,
            legacy: suspend () -> LegacyTargets,
        ): KatekiDatabase =
            Room
                .databaseBuilder<KatekiDatabase>(context, context.getDatabasePath(FILE_NAME).absolutePath)
                .addMigrations(
                    MIGRATION_1_2,
                    migration2To3(legacy),
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                ).setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()

        /** An in-memory database for tests. */
        fun inMemory(): KatekiDatabase =
            Room
                .inMemoryDatabaseBuilder<KatekiDatabase>()
                .setDriver(BundledSQLiteDriver())
                .build()
    }
}
