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
    fun `replaceMeals moves meals across days cleanly without duplicating ids`() =
        runTest {
            val yesterday = today.minusDays(1)
            val tomorrow = today.plusDays(1)
            val m1 = meal(1, 9, "Breakfast")
            val m2 = meal(2, 13, "Lunch")
            val repo = InMemoryDiaryRepository(mapOf(today to listOf(m1, m2)))

            val moved = meal(3, 14, "Lunch")
            repo.replaceMeals(listOf(m2.id), listOf(DatedMeal(tomorrow, moved)))

            repo.meals(today).test {
                assertThat(awaitItem()).containsExactly(m1)
            }
            repo.meals(tomorrow).test {
                assertThat(awaitItem()).containsExactly(moved)
            }

            // Upserting the same id onto a new day removes it from the previous day like Room's primary key.
            repo.upsert(yesterday, m1)
            repo.meals(today).test {
                assertThat(awaitItem()).isEmpty()
            }
            repo.meals(yesterday).test {
                assertThat(awaitItem()).containsExactly(m1)
            }
        }

    @Test
    fun `saved products sort by recency, and remove and restore by key`() =
        runTest {
            fun memory(
                key: String,
                updatedMs: Long,
            ) = FoodMemory(key, key, 100.0, WeightState.AS_SERVED, key, Nutrients(100.0, 1.0, 2.0, 3.0), 0, updatedMs)
            val oats = memory("off_1", updatedMs = 1)
            val rice = memory("off_2", updatedMs = 5)
            val milk = memory("off_3", updatedMs = 9)
            val repo = InMemoryFoodMemoryRepository(listOf(oats, rice, milk))

            repo.memories.test {
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_3", "off_2", "off_1").inOrder()

                assertThat(repo.remove("off_2")).isEqualTo(rice)
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_3", "off_1").inOrder()
                assertThat(repo.remove("off_2")).isNull()

                repo.restore(rice)
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_3", "off_2", "off_1").inOrder()
            }
        }
}
