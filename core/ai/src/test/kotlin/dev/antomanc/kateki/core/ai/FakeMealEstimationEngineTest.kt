package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.fake.DemoDay
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class FakeMealEstimationEngineTest {
    private val ids = SequentialIds()
    private val engine = FakeMealEstimationEngine(Language.IT, ids)
    private val vegan = DietPreferences(DietaryProfile.VEGAN)
    private val omnivore = DietPreferences(DietaryProfile.OMNIVORE)

    @Test
    fun `demo day totals 948 kcal and leaves 1352`() {
        val summary = NutritionCalculator.summary(DemoDay.meals(Language.IT, ids), Targets(2300, 140, 260, 75))

        assertThat(summary.consumed.kcal).isEqualTo(948)
        assertThat(summary.consumed.protein).isEqualTo(31)
        assertThat(summary.consumed.carbs).isEqualTo(131)
        assertThat(summary.consumed.fat).isEqualTo(32)
        assertThat(summary.remainingKcal).isEqualTo(1352)
    }

    @Test
    fun `estimate takes the simulated latency`() =
        runTest {
            engine.estimate(MealInput("tofu e zucchine"), vegan)

            assertThat(currentTime).isEqualTo(1200)
        }

    @Test
    fun `cooking oil is a separate added-fat item`() =
        runTest {
            val estimate = engine.estimate(MealInput("riso con tofu"), vegan)

            val oil = estimate.items.single { it.isAddedFat }
            assertThat(oil.name).isEqualTo("Olio EVO")
            assertThat(oil.grams).isEqualTo(10.0)
        }

    @Test
    fun `vegan prior resolves ambiguous words to plant foods`() =
        runTest {
            val vegan = engine.estimate(MealInput("caffè macchiato"), vegan)
            val omni = engine.estimate(MealInput("caffè macchiato"), omnivore)

            assertThat(vegan.items.map { it.foodKey }).contains("soy_drink")
            assertThat(omni.items.map { it.foodKey }).contains("cow_milk")
        }

    @Test
    fun `clarification options carry precomputed items with a meaningful spread`() =
        runTest {
            val estimate = engine.estimate(MealInput("porridge"), vegan)

            val options = estimate.clarification!!.options
            assertThat(options.map { it.label }).containsExactly("Soia", "Avena").inOrder()
            val protein = options.map { NutritionCalculator.exactTotals(it.items).protein }
            assertThat(protein[0] - protein[1]).isWithin(1e-9).of(5.0)
        }

    @Test
    fun `unknown text falls back to a mixed plate titled after the input`() =
        runTest {
            val estimate = engine.estimate(MealInput("insalata di farro"), vegan)

            assertThat(estimate.title).isEqualTo("Insalata di farro")
            assertThat(estimate.items).hasSize(1)
            assertThat(estimate.clarification).isNull()
        }

    @Test
    fun `refine removes the oil when asked`() =
        runTest {
            val meal = readyMeal("pasta al pesto")

            val refined = engine.refine(meal, "senza olio", vegan)

            assertThat(refined.items.none { it.foodKey == "olive_oil" }).isTrue()
            assertThat(refined.items.map { it.foodKey }).contains("pasta")
        }

    @Test
    fun `refine sets the grams of the named ingredient`() =
        runTest {
            val meal = readyMeal("pasta al pesto")

            val refined = engine.refine(meal, "erano 150 g di pasta", vegan)

            assertThat(refined.items.single { it.foodKey == "pasta" }.grams).isEqualTo(150.0)
        }

    @Test
    fun `refine adds food it recognises`() =
        runTest {
            val meal = readyMeal("pane e hummus")

            val refined = engine.refine(meal, "anche una mela", vegan)

            assertThat(refined.items.map { it.foodKey }).contains("apple")
        }

    private suspend fun readyMeal(text: String): Meal {
        val estimate = engine.estimate(MealInput(text), vegan)
        return Meal(ids.next(), LocalTime.NOON, estimate.title, estimate.items, MealStatus.READY)
    }
}
