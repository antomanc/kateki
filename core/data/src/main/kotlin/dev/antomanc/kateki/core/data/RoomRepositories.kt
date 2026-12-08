package dev.antomanc.kateki.core.data

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.WeightLogEntity
import dev.antomanc.kateki.core.data.db.toEntity
import dev.antomanc.kateki.core.data.db.toKey
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.PortionLearning
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate

class RoomDiaryRepository(
    private val database: KatekiDatabase,
    private val clock: Clock,
) : DiaryRepository {
    private val dao = database.meals()

    override fun meals(date: LocalDate): Flow<List<Meal>> =
        dao
            .observeDay(date.toKey())
            .map { rows -> rows.map { it.toModel(clock.zone) } }
            .distinctUntilChanged()

    override fun mealsInRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, List<Meal>>> =
        dao
            .observeRange(from.toKey(), to.toKey())
            .map { rows ->
                rows.groupBy(
                    keySelector = { LocalDate.parse(it.meal.dateKey) },
                    valueTransform = { it.toModel(clock.zone) },
                )
            }.distinctUntilChanged()

    override suspend fun upsert(
        date: LocalDate,
        meal: Meal,
    ) = write { save(date, meal) }

    override suspend fun updateMeal(
        date: LocalDate,
        mealId: Long,
        transform: (Meal) -> Meal,
    ) = write {
        val current = dao.find(mealId) ?: return@write
        // The meal stays on the day it is saved on, whatever day the caller had in view.
        save(LocalDate.parse(current.meal.dateKey), transform(current.toModel(clock.zone)))
    }

    override suspend fun delete(
        date: LocalDate,
        mealId: Long,
    ) = dao.delete(mealId)

    override suspend fun withStatus(status: MealStatus): List<DatedMeal> =
        dao.withStatus(status).map { DatedMeal(LocalDate.parse(it.meal.dateKey), it.toModel(clock.zone)) }

    override suspend fun find(mealId: Long): DatedMeal? =
        dao.find(mealId)?.let { DatedMeal(LocalDate.parse(it.meal.dateKey), it.toModel(clock.zone)) }

    private suspend fun write(block: suspend () -> Unit) =
        database.useWriterConnection { connection -> connection.immediateTransaction { block() } }

    /** Replaces the meal and its items. Runs inside [write]'s transaction. */
    private suspend fun save(
        date: LocalDate,
        meal: Meal,
    ) {
        val previous = dao.find(meal.id)?.meal
        // A clarification that was there and is gone has been answered (or refined away).
        val resolved =
            previous?.clarificationResolved == true ||
                (previous?.clarificationJson != null && meal.clarification == null)
        dao.upsertMeal(meal.toEntity(date, clock.zone, resolved))
        dao.deleteItems(meal.id)
        dao.insertItems(meal.items.mapIndexed { index, item -> item.toEntity(meal.id, index) })
    }
}

class RoomPresetRepository(
    private val database: KatekiDatabase,
    private val clock: Clock,
) : PresetRepository {
    private val dao = database.presets()

    override val presets: Flow<List<Preset>> =
        dao.observeAll().map { rows -> rows.map { it.toModel() } }.distinctUntilChanged()

    override suspend fun add(preset: Preset) =
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                dao.deleteByAlias(preset.name)
                dao.upsert(preset.toEntity(usageCount = 0, lastUsedMs = clock.millis()))
            }
        }

    override suspend fun recordUse(presetId: Long) = dao.recordUse(presetId, clock.millis())

    override suspend fun remove(presetId: Long) = dao.delete(presetId)

    override suspend fun rename(
        presetId: Long,
        name: String,
    ) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) dao.rename(presetId, trimmed)
    }
}

class RoomFoodMemoryRepository(
    private val database: KatekiDatabase,
    private val clock: Clock,
) : FoodMemoryRepository {
    private val dao = database.foodMemory()

    override suspend fun recordPortion(
        item: MealItem,
        grams: Double,
    ) = database.useWriterConnection { connection ->
        connection.immediateTransaction {
            val existing = dao.find(item.foodKey)
            val learned = PortionLearning.learn(existing?.toModel(), item, grams, clock.millis())
            dao.upsert(learned.toEntity(id = existing?.id ?: 0))
        }
    }

    override suspend fun rememberProduct(item: MealItem) =
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                if (dao.find(item.foodKey) == null) dao.upsert(PortionLearning.product(item, clock.millis()).toEntity(id = 0))
            }
        }

    override suspend fun top(limit: Int): List<FoodMemory> = dao.top(limit).map { it.toModel() }

    override val memories: Flow<List<FoodMemory>> =
        dao
            .observeAll()
            .map { rows -> rows.map { it.toModel() } }
            .distinctUntilChanged()

    override suspend fun updateGrams(
        canonicalKey: String,
        grams: Double,
    ): Boolean = dao.updateGrams(canonicalKey, grams, clock.millis()) > 0

    /** Reads and deletes in one transaction, so the undo puts back exactly what was removed. */
    override suspend fun remove(canonicalKey: String): FoodMemory? =
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                val existing = dao.find(canonicalKey) ?: return@immediateTransaction null
                dao.delete(canonicalKey)
                existing.toModel()
            }
        }

    /** Puts a forgotten memory back unless the diary learned the food again meanwhile: the newer learning wins. */
    override suspend fun restore(memory: FoodMemory) =
        database.useWriterConnection { connection ->
            connection.immediateTransaction {
                if (dao.find(memory.canonicalKey) == null) dao.upsert(memory.toEntity(id = 0))
            }
        }
}

class RoomWeightRepository(
    database: KatekiDatabase,
    private val clock: Clock,
) : WeightRepository {
    private val dao = database.weightLogs()

    override val weights: Flow<List<WeightEntry>> =
        dao
            .observeAll()
            .map { rows -> rows.map { WeightEntry(LocalDate.parse(it.dateKey), it.weightKg, it.timestampMs) } }
            .distinctUntilChanged()

    override suspend fun log(
        date: LocalDate,
        weightKg: Double,
    ) = dao.upsert(WeightLogEntity(dateKey = date.toKey(), weightKg = weightKg, timestampMs = clock.millis()))

    override suspend fun put(entry: WeightEntry) =
        dao.upsert(WeightLogEntity(dateKey = entry.date.toKey(), weightKg = entry.weightKg, timestampMs = entry.timestampMs))

    override suspend fun delete(date: LocalDate) = dao.delete(date.toKey())
}
