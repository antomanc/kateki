package dev.antomanc.kateki.core.data.health

import dev.antomanc.kateki.core.data.DatedMeal
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.nutrition.MealRef
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** Where logged meals are mirrored. One record per meal, replaced on every change. */
interface NutritionSink {
    /** Writes or replaces the meal's record. */
    suspend fun write(
        date: LocalDate,
        meal: Meal,
    )

    suspend fun delete(mealId: Long)
}

/** The sink lost its permission; the mirror turns itself off rather than fail every write. */
class SinkRevokedException(
    cause: Throwable,
) : Exception("Write permission revoked", cause)

/**
 * Health Connect refused a call although the permissions are still granted, as it does for a
 * read while the app is in the background, or its service failed: skip this time, and leave
 * the switch on.
 */
class HealthUnavailableException(
    cause: Throwable,
) : Exception("Health Connect refused the call for now", cause)

/**
 * The diary, mirrored to a [NutritionSink] while `settings.healthConnect` is on (SPEC §3.4).
 * Writes run in [scope] so logging never waits for Health Connect; only meals with values
 * (`READY`) are mirrored, and a meal that stops being one loses its record. A change Health
 * Connect could not take is kept in [pending] and brought in line by [retryPending].
 */
class MirroredDiaryRepository(
    private val diary: DiaryRepository,
    private val sink: NutritionSink,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val pending: PendingHealthChanges = InMemoryPendingHealthChanges(),
    private val clock: Clock = Clock.systemDefaultZone(),
) : DiaryRepository {
    /** One mirror at a time, each reading the meal as it is now, so the last write always wins. */
    private val mutex = Mutex()

    override fun meals(date: LocalDate): Flow<List<Meal>> = diary.meals(date)

    override fun foodHistory(through: LocalDate) = diary.foodHistory(through)

    override fun dailyTotals(from: LocalDate, to: LocalDate) = diary.dailyTotals(from, to)

    override fun loggedDates(from: LocalDate, to: LocalDate) = diary.loggedDates(from, to)

    override fun mealsInRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<Map<LocalDate, List<Meal>>> = diary.mealsInRange(from, to)

    override suspend fun replaceMeals(
        deleteIds: List<Long>,
        upsertMeals: List<DatedMeal>,
    ) {
        diary.replaceMeals(deleteIds, upsertMeals)
        (deleteIds + upsertMeals.map { it.meal.id }).distinct().forEach(::mirror)
    }

    override suspend fun upsert(
        date: LocalDate,
        meal: Meal,
    ) {
        diary.upsert(date, meal)
        mirror(meal.id)
    }

    override suspend fun updateMeal(
        date: LocalDate,
        mealId: Long,
        transform: (Meal) -> Meal,
    ) {
        diary.updateMeal(date, mealId, transform)
        mirror(mealId)
    }

    override suspend fun delete(
        date: LocalDate,
        mealId: Long,
    ) {
        diary.delete(date, mealId)
        mirror(mealId)
    }

    override suspend fun withStatus(status: MealStatus): List<DatedMeal> = diary.withStatus(status)

    override suspend fun find(mealId: Long): DatedMeal? = diary.find(mealId)

    /** Writes [meals] again, as they are now: their values changed without an edit (the nutrient backfill). */
    fun rewrite(meals: List<MealRef>) {
        meals.forEach { mirror(it.mealId) }
    }

    /** Mirrors the meal as it is saved now, found by id: the day a caller passed may be stale. */
    private fun mirror(mealId: Long) {
        scope.launch {
            mutex.withLock {
                if (settings.settings.first().healthConnect) sync(mealId)
            }
        }
    }

    /**
     * Brings every record Health Connect missed while it was unavailable in line with the meal as
     * it is now; stops at the first one it still refuses. With the switch off they are forgotten.
     */
    suspend fun retryPending() {
        mutex.withLock {
            if (!settings.settings.first().healthConnect) {
                pending.clear(HealthRecordKind.MEAL)
                return
            }
            for (key in pending.keys(HealthRecordKind.MEAL)) {
                val mealId = key.toLongOrNull()
                if (mealId == null) {
                    pending.remove(HealthRecordKind.MEAL, key)
                } else if (!sync(mealId)) {
                    return
                }
            }
        }
    }

    /**
     * Writes or deletes the meal's record to match the saved meal; false when Health Connect is
     * unavailable. Health Connect rejects later times even on the current day.
     * Use the same zone and DST resolution as HealthConnectSink when checking the record start.
     */
    private suspend fun sync(mealId: Long): Boolean {
        val saved = diary.find(mealId)
        return try {
            if (saved != null && saved.meal.status == MealStatus.READY) {
                val start =
                    saved.date
                        .atTime(saved.meal.time)
                        .atZone(clock.zone)
                        .toInstant()
                if (start.isAfter(clock.instant())) {
                    pending.add(HealthRecordKind.MEAL, mealId.toString())
                    return true
                }
                sink.write(saved.date, saved.meal)
            } else {
                sink.delete(mealId)
            }
            pending.remove(HealthRecordKind.MEAL, mealId.toString())
            true
        } catch (_: SinkRevokedException) {
            settings.update { it.copy(healthConnect = false) }
            pending.clear(HealthRecordKind.MEAL)
            false
        } catch (_: HealthUnavailableException) {
            // Refused although granted, or the service failed: the switch stays on and the change waits.
            pending.add(HealthRecordKind.MEAL, mealId.toString())
            false
        }
    }
}
