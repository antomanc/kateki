package dev.antomanc.kateki.core.data

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.db.DailyTargetEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.TargetSource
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
import dev.antomanc.kateki.core.model.TargetOrigin
import dev.antomanc.kateki.core.model.Targets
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
        val current = dao.find(mealId)?.toModel(clock.zone) ?: return@write
        save(date, transform(current))
    }

    override suspend fun delete(
        date: LocalDate,
        mealId: Long,
    ) = dao.delete(mealId)

    override suspend fun withStatus(status: MealStatus): List<DatedMeal> =
        dao.withStatus(status).map { DatedMeal(LocalDate.parse(it.meal.dateKey), it.toModel(clock.zone)) }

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

    override suspend fun top(limit: Int): List<FoodMemory> = dao.top(limit).map { it.toModel() }
}

class RoomDailyTargetRepository(
    database: KatekiDatabase,
) : DailyTargetRepository {
    private val dao = database.dailyTargets()

    override fun observe(date: LocalDate): Flow<Targets?> =
        dao
            .observe(date.toKey())
            .map { entity ->
                entity?.let {
                    dev.antomanc.kateki.core.model
                        .Targets(it.kcal, it.proteinG, it.carbsG, it.fatG)
                }
            }.distinctUntilChanged()

    override suspend fun set(
        date: LocalDate,
        targets: Targets,
        origin: TargetOrigin,
    ) {
        val source =
            when (origin) {
                TargetOrigin.MANUAL -> TargetSource.MANUAL
                TargetOrigin.ADAPTIVE_TDEE -> TargetSource.ADAPTIVE_TDEE
            }
        dao.upsert(
            DailyTargetEntity(
                dateKey = date.toKey(),
                kcal = targets.kcal,
                proteinG = targets.protein,
                carbsG = targets.carbs,
                fatG = targets.fat,
                source = source,
            ),
        )
    }

    override suspend fun clear(date: LocalDate) = dao.delete(date.toKey())

    override suspend fun all(): List<DatedTarget> =
        dao.all().map { entity ->
            DatedTarget(
                date = LocalDate.parse(entity.dateKey),
                targets =
                    dev.antomanc.kateki.core.model
                        .Targets(entity.kcal, entity.proteinG, entity.carbsG, entity.fatG),
                origin =
                    when (entity.source) {
                        TargetSource.MANUAL -> {
                            TargetOrigin.MANUAL
                        }

                        TargetSource.ADAPTIVE_TDEE -> {
                            TargetOrigin.ADAPTIVE_TDEE
                        }
                    },
            )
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
