package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.fake.FakeMealPlannerEngine
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.math.abs
import kotlin.time.Duration

class FakeMealPlannerEngineTest {
    private val engine = FakeMealPlannerEngine(Language.IT, SequentialIds(), latency = Duration.ZERO)
    private val summary = DaySummary(RoundedNutrients(1400, 80, 170, 45), Targets(2000, 120, 230, 65), remainingKcal = 600)

    private fun request(
        diet: DietaryProfile,
        target: MealPlanTarget = MealPlanTarget.Custom(kcal = 600),
    ) = MealPlanRequest(instruction = "cena", target = target, summary = summary, diet = DietPreferences(diet))

    @Test
    fun `a fresh plan follows the diet and lands near the target`() =
        runTest {
            val vegan = engine.plan(request(DietaryProfile.VEGAN))
            val omnivore = engine.plan(request(DietaryProfile.OMNIVORE))

            assertThat(vegan.items.map { it.item.foodKey }).contains("tofu")
            assertThat(omnivore.items.map { it.item.foodKey }).doesNotContain("tofu")
            assertThat(abs(vegan.totals.kcal - 600)).isAtMost(42)
            assertThat(
                vegan.items
                    .single { it.item.isAddedFat }
                    .item.grams % 5.0,
            ).isEqualTo(0.0)
            assertThat(vegan.note).isNotEmpty()
        }

    @Test
    fun `refining keeps pinned grams and drops what was excluded`() =
        runTest {
            val first = engine.plan(request(DietaryProfile.VEGAN))
            val pinnedRice = first.items.first { it.item.foodKey == "rice" }.copy(pinned = true)
            val current = first.copy(items = first.items.map { if (it.item.foodKey == "rice") pinnedRice else it })

            val refined =
                engine.plan(
                    request(DietaryProfile.VEGAN, MealPlanTarget.Custom(kcal = 800))
                        .copy(currentProposal = current, excludedNames = listOf("Zucchine grigliate")),
                )

            assertThat(refined.items).contains(pinnedRice)
            assertThat(refined.items.map { it.item.foodKey }).doesNotContain("zucchini")
            assertThat(refined.totals.kcal).isGreaterThan(first.totals.kcal)
        }

    @Test
    fun `scanned products join the plate`() =
        runTest {
            val yogurt =
                MealItem(50, "off:1", "Yogurt di soia", 125.0, Nutrients(52.0, 4.1, 2.3, 2.6), WeightState.AS_SERVED, NutritionSource.OFF)
            val plan =
                engine.plan(
                    request(
                        DietaryProfile.VEGAN,
                        MealPlanTarget.Free,
                    ).copy(scannedProducts = listOf(PlannedBarcodeProduct("1", yogurt, pinned = true))),
                )

            assertThat(plan.items.first().item).isEqualTo(yogurt)
            assertThat(plan.items.first().pinned).isTrue()
        }
}
