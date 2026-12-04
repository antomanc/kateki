package dev.antomanc.kateki.core.data

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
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
    ) = Meal(id, LocalTime.of(hour, 0), title, emptyList(), MealStatus.READY)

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
}
