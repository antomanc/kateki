package dev.antomanc.kateki.core.data.db

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        MealEntity::class,
        MealItemEntity::class,
        FoodPresetEntity::class,
        FoodMemoryEntity::class,
        WeightLogEntity::class,
        DailyTargetEntity::class,
    ],
    version = 1,
)
abstract class KatekiDatabase : RoomDatabase() {
    abstract fun meals(): MealDao

    abstract fun presets(): PresetDao

    abstract fun foodMemory(): FoodMemoryDao

    abstract fun backup(): BackupDao

    companion object {
        const val FILE_NAME = "kateki.db"

        /** The app's database, on the bundled SQLite so every device runs the same engine. */
        fun open(context: Context): KatekiDatabase =
            Room
                .databaseBuilder<KatekiDatabase>(context, context.getDatabasePath(FILE_NAME).absolutePath)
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
