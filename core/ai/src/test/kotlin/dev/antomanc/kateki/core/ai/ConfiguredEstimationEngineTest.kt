package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfiguredEstimationEngineTest {
    private val diet = DietPreferences(DietaryProfile.OMNIVORE)
    private val claude = AiSetup(AiConfig(AiProvider.ANTHROPIC, "claude-opus-5-5"), "sk-test")
    private var setup: AiSetup? = claude
    private val built = mutableListOf<AiSetup>()
    private val engine =
        ConfiguredEstimationEngine({ setup }) { chosen ->
            built += chosen
            Echo(chosen.config.model)
        }

    @Test
    fun `the engine is built once per setup and rebuilt when it changes`() =
        runTest {
            engine.estimate(MealInput("pasta"), diet)
            engine.estimate(MealInput("riso"), diet)
            setup = claude.copy(config = claude.config.copy(model = "claude-sonnet-5-5"))
            val estimate = engine.estimate(MealInput("pane"), diet)

            assertThat(built.map { it.config.model }).containsExactly("claude-opus-5-5", "claude-sonnet-5-5").inOrder()
            assertThat(estimate.title).isEqualTo("claude-sonnet-5-5")
        }

    @Test
    fun `a missing provider or key is reported as not configured`() {
        for (missing in listOf(null, claude.copy(apiKey = null), claude.copy(apiKey = " "))) {
            setup = missing
            val error = assertThrows(EstimationException::class.java) { runBlocking { engine.estimate(MealInput("pasta"), diet) } }
            assertThat(error.reason).isEqualTo(EstimationErrorReason.NOT_CONFIGURED)
        }
        assertThat(built).isEmpty()
    }

    @Test
    fun `a saved meal named exactly logs without a provider, anything else still needs one`() {
        val bread = MealItem(1, "bread", "Pane", 60.0, Nutrients(250.0, 9.0, 48.0, 2.0), WeightState.AS_SERVED, NutritionSource.CURATED)
        val personal =
            object : PersonalFoods {
                override suspend fun memories(limit: Int) = emptyList<FoodMemory>()

                override suspend fun presets() = listOf(Preset(9, "Pane e hummus", listOf(bread)))
            }
        val offline =
            ConfiguredEstimationEngine({ null }, PresetShortcut(personal, SequentialIds(100))) { error("no engine without a setup") }

        val estimate = runBlocking { offline.estimate(MealInput(" pane e hummus"), diet) }
        val error = assertThrows(EstimationException::class.java) { runBlocking { offline.estimate(MealInput("pasta"), diet) } }

        assertThat(estimate.title).isEqualTo("Pane e hummus")
        assertThat(estimate.items.single().copy(id = bread.id)).isEqualTo(bread)
        assertThat(error.reason).isEqualTo(EstimationErrorReason.NOT_CONFIGURED)
    }

    @Test
    fun `a saved meal with impossible values fails instead of logging`() {
        val corrupt = MealItem(1, "bread", "Pane", 60.0, Nutrients(250.0, 90.0, 48.0, 2.0), WeightState.AS_SERVED, NutritionSource.CURATED)
        val personal =
            object : PersonalFoods {
                override suspend fun presets() = listOf(Preset(9, "Pane", listOf(corrupt)))

                override suspend fun memories(limit: Int) = emptyList<FoodMemory>()
            }
        val shortcut = PresetShortcut(personal, SequentialIds(100))

        assertThrows(EstimationException::class.java) { runBlocking { shortcut.match(MealInput("pane")) } }
    }

    @Test
    fun `a local server runs without a key`() =
        runTest {
            setup = AiSetup(AiConfig(AiProvider.CUSTOM, "llama", "http://localhost:8080/v1"), apiKey = null)

            assertThat(engine.estimate(MealInput("pasta"), diet).title).isEqualTo("llama")
        }

    private class Echo(
        private val title: String,
    ) : MealEstimationEngine {
        override suspend fun estimate(
            input: MealInput,
            diet: DietPreferences,
        ) = MealEstimate(title, emptyList())

        override suspend fun refine(
            meal: Meal,
            instruction: String,
            diet: DietPreferences,
        ) = MealEstimate(title, emptyList())
    }
}
