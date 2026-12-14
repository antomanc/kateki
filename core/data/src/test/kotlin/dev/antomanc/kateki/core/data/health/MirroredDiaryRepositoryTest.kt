package dev.antomanc.kateki.core.data.health

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.DataStoreSettingsRepository
import dev.antomanc.kateki.core.data.DatedMeal
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class MirroredDiaryRepositoryTest {
    private val day = LocalDate.of(2026, 12, 4)
    private val settings = InMemorySettingsRepository(DataStoreSettingsRepository.DEFAULTS.copy(healthConnect = true))
    private val written = mutableListOf<String>()
    private var lastWritten: Meal? = null
    private var revoked = false
    private var unavailable = false
    private val sink =
        object : NutritionSink {
            override suspend fun write(
                date: LocalDate,
                meal: Meal,
            ) {
                if (revoked) throw SinkRevokedException(SecurityException("revoked"))
                if (unavailable) throw HealthUnavailableException(IllegalStateException("service gone"))
                lastWritten = meal
                written += "write ${meal.id} ${meal.title}"
            }

            override suspend fun delete(mealId: Long) {
                if (unavailable) throw HealthUnavailableException(IllegalStateException("service gone"))
                written += "delete $mealId"
            }
        }
    private val pending = InMemoryPendingHealthChanges()

    private var currentDay = day
    private var now = LocalTime.NOON
    private val clock: Clock =
        object : Clock() {
            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: java.time.ZoneId) = this

            override fun instant() = currentDay.atTime(now).toInstant(ZoneOffset.UTC)
        }

    private fun TestScope.diary() = MirroredDiaryRepository(InMemoryDiaryRepository(), sink, settings, backgroundScope, pending, clock)

    private fun meal(
        state: MealState,
        title: String = "Pasta",
    ) = Meal(1, LocalTime.NOON, title, state)

    @Test
    fun `ready meals are written, edits replace them and deletion removes them`() =
        runTest {
            val diary = diary()
            diary.upsert(day, meal(MealState.Pending(MealInput("pasta"))))
            runCurrent()
            diary.updateMeal(day, 1) { it.markReady(emptyList()) }
            runCurrent()
            diary.updateMeal(day, 1) { it.copy(title = "Pasta al pesto") }
            runCurrent()
            diary.delete(day, 1)
            runCurrent()

            assertThat(written).containsExactly("delete 1", "write 1 Pasta", "write 1 Pasta al pesto", "delete 1").inOrder()
        }

    @Test
    fun `changes that land together end in the latest state`() =
        runTest {
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            diary.updateMeal(day, 1) { it.copy(title = "Pasta al pesto") }
            runCurrent()

            assertThat(written.last()).isEqualTo("write 1 Pasta al pesto")
        }

    @Test
    fun `nothing is written while the toggle is off`() =
        runTest {
            settings.update { it.copy(healthConnect = false) }
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()

            assertThat(written).isEmpty()
        }

    @Test
    fun `a revoked permission turns the toggle off`() =
        runTest {
            revoked = true
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()

            assertThat(settings.settings.first().healthConnect).isFalse()
        }

    @Test
    fun `an unavailable Health Connect skips the change and leaves the toggle on`() =
        runTest {
            unavailable = true
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()
            unavailable = false
            diary.updateMeal(day, 1) { it.copy(title = "Pasta al pesto") }
            runCurrent()

            assertThat(settings.settings.first().healthConnect).isTrue()
            assertThat(written).containsExactly("write 1 Pasta al pesto")
        }

    @Test
    fun `an edit passed a stale day mirrors the meal on its own day instead of deleting it`() =
        runTest {
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()
            diary.updateMeal(day.plusDays(1), 1) { it.copy(title = "Pasta al pesto") }
            runCurrent()

            assertThat(written).containsExactly("write 1 Pasta", "write 1 Pasta al pesto").inOrder()
            assertThat(diary.find(1)?.date).isEqualTo(day)
        }

    @Test
    fun `a deletion Health Connect missed is retried, so no record outlives its meal`() =
        runTest {
            val diary = diary()
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()
            unavailable = true
            diary.delete(day, 1)
            runCurrent()
            diary.retryPending()
            assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("1")

            unavailable = false
            diary.retryPending()

            assertThat(written).containsExactly("write 1 Pasta", "delete 1").inOrder()
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `a write Health Connect missed is retried with the meal as it is now`() =
        runTest {
            val diary = diary()
            unavailable = true
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()
            unavailable = false
            diary.retryPending()

            assertThat(written).containsExactly("write 1 Pasta")
        }

    @Test
    fun `with the switch off the waiting changes are forgotten`() =
        runTest {
            val diary = diary()
            unavailable = true
            diary.upsert(day, meal(MealState.Ready(emptyList())))
            runCurrent()
            settings.update { it.copy(healthConnect = false) }
            unavailable = false
            diary.retryPending()

            assertThat(written).isEmpty()
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `a move from 15 to 20 and subsequent edits wait for dinner and retry only the latest state`() =
        runTest {
            now = LocalTime.of(17, 0)
            val diary = diary()
            val pasta = MealItem(1, "pasta", "Pasta", 100.0, Nutrients(350.0, 12.0, 72.0, 2.0), WeightState.RAW, NutritionSource.CREA)
            val oil = MealItem(2, "oil", "Olio", 5.0, Nutrients(900.0, 0.0, 0.0, 100.0), WeightState.RAW, NutritionSource.CREA)
            val lunch = meal(MealState.Ready(listOf(pasta, oil))).copy(time = LocalTime.of(15, 0))
            diary.upsert(day, lunch)
            runCurrent()
            val dinner = lunch.copy(time = LocalTime.of(20, 0))
            diary.replaceMeals(emptyList(), listOf(DatedMeal(day, dinner)))
            runCurrent()
            diary.updateMeal(day, dinner.id) { it.withItems(it.items.filterNot { item -> item.id == oil.id }) }
            runCurrent()
            diary.retryPending()
            assertThat(written).containsExactly("write 1 Pasta")
            assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("1")
            assertThat(diary.find(1)?.meal?.time).isEqualTo(dinner.time)

            now = dinner.time
            diary.retryPending()
            diary.retryPending()
            assertThat(written).containsExactly("write 1 Pasta", "write 1 Pasta").inOrder()
            assertThat(lastWritten).isEqualTo(dinner.withItems(listOf(pasta)))
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `pre-logged future meals wait in pending and sync once their day arrives`() =
        runTest {
            val diary = diary()
            val tomorrow = day.plusDays(1)
            diary.upsert(tomorrow, meal(MealState.Ready(emptyList()), title = "Colazione"))
            runCurrent()

            assertThat(written).isEmpty()
            assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("1")

            // Still future on the same day: retry keeps it waiting without touching Health Connect.
            diary.retryPending()
            assertThat(written).isEmpty()
            assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("1")

            // Once tomorrow arrives, foreground retry mirrors it and clears pending.
            currentDay = tomorrow
            diary.retryPending()
            assertThat(written).containsExactly("write 1 Colazione")
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `a pre-logged future meal deleted before its day arrives is never written`() =
        runTest {
            val diary = diary()
            val tomorrow = day.plusDays(1)
            diary.upsert(tomorrow, meal(MealState.Ready(emptyList()), title = "Colazione"))
            runCurrent()
            diary.delete(tomorrow, 1)
            runCurrent()

            assertThat(written).containsExactly("delete 1")
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `moving a synced meal to a future day deletes the old record and defers the new one until that day`() =
        runTest {
            val diary = diary()
            val tomorrow = day.plusDays(1)
            val original = meal(MealState.Ready(emptyList()), title = "Pranzo")
            diary.upsert(day, original)
            runCurrent()

            val moved = original.copy(id = 2)
            diary.replaceMeals(listOf(original.id), listOf(DatedMeal(tomorrow, moved)))
            runCurrent()

            assertThat(written).containsExactly("write 1 Pranzo", "delete 1").inOrder()
            assertThat(pending.keys(HealthRecordKind.MEAL)).containsExactly("2")

            currentDay = tomorrow
            diary.retryPending()
            assertThat(written).containsExactly("write 1 Pranzo", "delete 1", "write 2 Pranzo").inOrder()
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }

    @Test
    fun `moving a synced meal to a past day deletes the old record and writes the new one`() =
        runTest {
            val diary = diary()
            val yesterday = day.minusDays(1)
            val original = meal(MealState.Ready(emptyList()), title = "Pranzo")
            diary.upsert(day, original)
            runCurrent()

            val moved = original.copy(id = 2)
            diary.replaceMeals(listOf(original.id), listOf(DatedMeal(yesterday, moved)))
            runCurrent()

            assertThat(written).containsExactly("write 1 Pranzo", "delete 1", "write 2 Pranzo").inOrder()
            assertThat(pending.keys(HealthRecordKind.MEAL)).isEmpty()
        }
}
