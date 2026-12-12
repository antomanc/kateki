package dev.antomanc.kateki.core.data

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import kotlin.time.measureTime

/** Run with KATEKI_BENCH_HISTORY=1 for the full six-month profile. Timings never decide pass/fail. */
@RunWith(RobolectricTestRunner::class)
class HistoryReadTest {
    private val benchmark = System.getenv("KATEKI_BENCH_HISTORY") == "1"
    private val start = LocalDate.of(2026, 1, 1)
    private val days = if (benchmark) 180 else 3
    private val end = start.plusDays(days - 1L)

    @Test
    fun projectedHistoryMatchesFullMeals() {
        val database = KatekiDatabase.inMemory()
        try {
            runBlocking { compare(RoomDiaryRepository(database, Clock.systemUTC())) }
        } finally {
            database.close()
        }
    }

    private suspend fun compare(diary: DiaryRepository) {
        repeat(days) { day ->
            repeat(4) { slot ->
                val id = day * 4L + slot + 1
                val meal = Meal(id, LocalTime.of(8 + slot * 4, 0), "Meal $id", MealState.Ready(List(4) { ingredient(id * 4 + it) }))
                diary.upsert(start.plusDays(day.toLong()), meal)
            }
        }

        suspend fun full() = diary.mealsInRange(start, end).first().mapValues { NutritionCalculator.consumed(it.value) }

        suspend fun projected() = diary.dailyTotals(start, end).first()
        val expected = full()
        assertThat(expected).hasSize(days)
        assertThat(projected()).isEqualTo(expected)
        if (!benchmark) return
        val samples = listOf(mutableListOf<Long>(), mutableListOf<Long>())
        repeat(25) { pass ->
            for (method in listOf(pass % 2, 1 - pass % 2)) {
                val duration =
                    measureTime {
                        check((if (method == 0) full() else projected()) == expected)
                    }
                if (pass >= 5) samples[method].add(duration.inWholeMicroseconds)
            }
        }
        samples.forEachIndexed { method, timings ->
            val sorted = timings.sorted()
            println("History read method=$method n=20 p50=${sorted[9]} us p95=${sorted[18]} us")
        }
    }

    private fun ingredient(id: Long) =
        MealItem(
            id,
            "test",
            "Food $id",
            50.25 + id % 120,
            Nutrients(270.0, 10.1, 40.3, 7.6),
            WeightState.COOKED,
            NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(Nutrient.entries.take(10).associateWith { 3.5 }),
        )
}
