package dev.antomanc.kateki.core.data.db

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        MealEntity::class,
        MealItemEntity::class,
        FoodPresetEntity::class,
        FoodMemoryEntity::class,
        WeightLogEntity::class,
        DailyTargetEntity::class,
        OffCacheEntity::class,
    ],
    version = 2,
)
abstract class KatekiDatabase : RoomDatabase() {
    abstract fun meals(): MealDao

    abstract fun presets(): PresetDao

    abstract fun foodMemory(): FoodMemoryDao

    abstract fun backup(): BackupDao

    abstract fun offCache(): OffCacheDao

    abstract fun dailyTargets(): DailyTargetDao

    abstract fun weightLogs(): WeightLogDao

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

        /** The app's database, on the bundled SQLite so every device runs the same engine. */
        fun open(context: Context): KatekiDatabase =
            Room
                .databaseBuilder<KatekiDatabase>(context, context.getDatabasePath(FILE_NAME).absolutePath)
                .addMigrations(MIGRATION_1_2)
                .setDriver(BundledSQLiteDriver())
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
