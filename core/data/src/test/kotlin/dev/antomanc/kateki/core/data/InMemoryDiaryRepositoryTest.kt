package dev.antomanc.kateki.core.data

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class InMemoryDiaryRepositoryTest {
    private val today = LocalDate.of(2026, 12, 4)

    private fun meal(
        id: Long,
        hour: Int,
        title: String = "m$id",
    ) = Meal(id, LocalTime.of(hour, 0), title, MealState.Ready(emptyList()))

    @Test
    fun `meals stay sorted by time and upsert replaces by id`() =
        runTest {
            val repo = InMemoryDiaryRepository(mapOf(today to listOf(meal(1, 13), meal(2, 8))))

            repo.meals(today).test {
                assertThat(awaitItem().map { it.id }).containsExactly(2L, 1L).inOrder()

                repo.upsert(today, meal(3, 10))
                assertThat(awaitItem().map { it.id }).containsExactly(2L, 3L, 1L).inOrder()

                repo.upsert(today, meal(3, 10, title = "renamed"))
                assertThat(awaitItem().single { it.id == 3L }.title).isEqualTo("renamed")

                repo.updateMeal(today, 3) { it.copy(title = "edited") }
                assertThat(awaitItem().single { it.id == 3L }.title).isEqualTo("edited")

                repo.delete(today, 2)
                assertThat(awaitItem().map { it.id }).containsExactly(3L, 1L).inOrder()
            }
        }

    @Test
    fun `other days are independent`() =
        runTest {
            val repo = InMemoryDiaryRepository(mapOf(today to listOf(meal(1, 9))))

            repo.meals(today.minusDays(1)).test {
                assertThat(awaitItem()).isEmpty()
            }
        }

    @Test
    fun `food memories sort by corrections then recency, and edit, remove and restore by key`() =
        runTest {
            fun memory(
                key: String,
                count: Int,
                updatedMs: Long,
            ) = FoodMemory(key, key, 100.0, WeightState.RAW, key, Nutrients(100.0, 1.0, 2.0, 3.0), count, updatedMs)
            val oats = memory("oats", count = 2, updatedMs = 1)
            val rice = memory("rice", count = 2, updatedMs = 5)
            val milk = memory("milk", count = 0, updatedMs = 9)
            val repo = InMemoryFoodMemoryRepository(listOf(oats, rice, milk))

            repo.memories.test {
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("rice", "oats", "milk").inOrder()

                assertThat(repo.updateGrams("milk", 250.0)).isTrue()
                assertThat(awaitItem().single { it.canonicalKey == "milk" }).isEqualTo(milk.copy(typicalGrams = 250.0, correctionCount = 1))

                assertThat(repo.remove("rice")).isEqualTo(rice)
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("oats", "milk").inOrder()
                assertThat(repo.remove("rice")).isNull()
                assertThat(repo.updateGrams("rice", 90.0)).isFalse()

                repo.restore(rice)
                assertThat(awaitItem().first()).isEqualTo(rice)
            }
        }
}
