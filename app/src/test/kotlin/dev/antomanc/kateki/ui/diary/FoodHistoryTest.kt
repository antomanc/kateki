package dev.antomanc.kateki.ui.diary

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class FoodHistoryTest {
    private val cookie = "Cantuccio vegano alle mandorle"

    @Test
    fun `whole words precede prefixes and typos even if older`() {
        val names = listOf("Cantuccio", "Cantuccini", cookie, "Cantucci")
        val index = FoodNameIndex(names) { it }
        assertThat(index.search("cantucci", 3)).containsExactly("Cantucci", "Cantuccio", "Cantuccini").inOrder()
        assertThat(index.search("mandor cantu", 3)).containsExactly(cookie)
        assertThat(index.search("cantucico mandorle", 3)).containsExactly(cookie)
        assertThat(index.search("cantucio", 3)).containsExactly("Cantuccio", cookie).inOrder()
        assertThat(index.search("cantucico mandrole", 3)).isEmpty()
        assertThat(index.search("mandorle senza zucchero", 3)).isEmpty()
    }

    @Test
    fun `normalize accents and punctuation without guessing short words or numbers`() {
        val index = FoodNameIndex(listOf("Caffè d’orzo", "Polpo", "Latte 123456")) { it }
        assertThat(index.search("orzo caffe", 3)).containsExactly("Caffè d’orzo")
        assertThat(index.search("pollo", 3)).isEmpty()
        assertThat(index.search("latte 123457", 3)).isEmpty()
        assertThat(index.search("di", 3)).isEmpty()
    }

    @Test
    fun `a custom item outside recent suggestions retains its portion unless weighed again`() =
        runBlocking<Unit> {
            val today = LocalDate.of(2026, 12, 16)
            val item =
                MealItem(
                    1,
                    "custom:cookie",
                    cookie,
                    32.0,
                    Nutrients(400.0, 10.0, 65.0, 11.0),
                    WeightState.AS_SERVED,
                    NutritionSource.AI_ESTIMATE,
                )
            val meal = Meal(1, LocalTime.NOON, "Merenda", MealState.Ready(listOf(item)))
            val diary = InMemoryDiaryRepository(mapOf(today.minusMonths(3) to listOf(meal)))
            val ui = MutableStateFlow(Transient(overlay = DayOverlay.QuickAdd(LocalTime.NOON)))
            val results = diary.quickAddHistory(today, ui)
            ui.value = ui.value.copy(draft = "cantuccio mandorle")
            assertThat(results.first { it.draft == ui.value.draft }.items).containsExactly(item)
            ui.value = ui.value.copy(draft = "50g cantuccio")
            assertThat(results.first { it.draft == ui.value.draft }.items).containsExactly(item.copy(grams = 50.0))
        }
}
