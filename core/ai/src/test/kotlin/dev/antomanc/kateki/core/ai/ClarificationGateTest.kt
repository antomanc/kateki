package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test

class ClarificationGateTest {
    private fun item(
        kcal: Double,
        protein: Double,
    ) = MealItem(1, "k", "food", 100.0, Nutrients(kcal, protein, 0.0, 0.0), WeightState.AS_SERVED, NutritionSource.CURATED)

    private fun clarification(vararg options: Pair<Double, Double>) =
        Clarification(
            "?",
            options.mapIndexed { i, (kcal, protein) -> ClarificationOption("o$i", i == 0, listOf(item(kcal, protein))) },
        )

    @Test
    fun `keeps a question that moves the day by 120 kcal`() {
        assertThat(ClarificationGate.filter(clarification(100.0 to 0.0, 220.0 to 0.0))).isNotNull()
    }

    @Test
    fun `keeps a question that moves protein by 5 g even if kcal barely change`() {
        assertThat(ClarificationGate.filter(clarification(83.0 to 7.5, 115.0 to 2.5))).isNotNull()
    }

    @Test
    fun `drops a question too small to matter`() {
        assertThat(ClarificationGate.filter(clarification(100.0 to 3.0, 180.0 to 1.0))).isNull()
    }

    @Test
    fun `drops a question with one or more than three options`() {
        assertThat(ClarificationGate.filter(clarification(100.0 to 0.0))).isNull()
        assertThat(ClarificationGate.filter(clarification(0.0 to 0.0, 200.0 to 0.0, 400.0 to 0.0, 600.0 to 0.0))).isNull()
    }

    @Test
    fun `drops options the diet rules out before judging the spread`() {
        val question =
            Clarification(
                "Butter or oil?",
                listOf(
                    ClarificationOption("Oil", true, listOf(item(90.0, 0.0).copy(foodKey = "oil"))),
                    ClarificationOption("Butter", false, listOf(item(220.0, 0.0).copy(foodKey = "butter"))),
                    ClarificationOption("None", false, listOf(item(0.0, 0.0).copy(foodKey = "none"))),
                ),
            )
        val dietClass = { meal: MealItem -> if (meal.foodKey == "butter") DietClass.VEGETARIAN else DietClass.PLANT }

        val vegan = ClarificationGate.filter(question, diet = DietaryProfile.VEGAN, dietClassOf = dietClass)
        val vegetarian = ClarificationGate.filter(question, diet = DietaryProfile.VEGETARIAN, dietClassOf = dietClass)

        assertThat(vegan).isNull()
        assertThat(vegetarian?.options?.map { it.label }).containsExactly("Oil", "Butter", "None").inOrder()
    }

    @Test
    fun `never questions a meal made only of presets`() {
        val preset = item(300.0, 10.0).copy(source = NutritionSource.PRESET)

        assertThat(ClarificationGate.filter(clarification(100.0 to 0.0, 400.0 to 0.0), mealItems = listOf(preset))).isNull()
    }

    @Test
    fun `drops the question when the diet rules out the current option`() {
        val question =
            Clarification(
                "Butter or oil?",
                listOf(
                    ClarificationOption("Butter", true, listOf(item(220.0, 0.0).copy(foodKey = "butter"))),
                    ClarificationOption("Oil", false, listOf(item(300.0, 0.0).copy(foodKey = "oil"))),
                    ClarificationOption("None", false, listOf(item(0.0, 0.0).copy(foodKey = "none"))),
                ),
            )
        val dietClass = { meal: MealItem -> if (meal.foodKey == "butter") DietClass.VEGETARIAN else DietClass.PLANT }

        // Oil and none would still be two options 300 kcal apart, but neither is what the meal holds.
        assertThat(ClarificationGate.filter(question, diet = DietaryProfile.VEGAN, dietClassOf = dietClass)).isNull()
        assertThat(ClarificationGate.filter(question, diet = DietaryProfile.VEGETARIAN, dietClassOf = dietClass)).isNotNull()
    }
}
