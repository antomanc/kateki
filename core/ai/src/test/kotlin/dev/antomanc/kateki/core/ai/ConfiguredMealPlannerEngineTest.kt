package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfiguredMealPlannerEngineTest {
    private val claude = AiSetup(AiConfig(AiProvider.ANTHROPIC, "claude-opus-5-5"), "sk-test")
    private var setup: AiSetup? = claude
    private val built = mutableListOf<AiSetup>()
    private val planner =
        ConfiguredMealPlannerEngine({ setup }) { chosen ->
            built += chosen
            MealPlannerEngine { MealPlanProposal(chosen.config.model, emptyList(), "") }
        }
    private val request =
        MealPlanRequest(
            instruction = "cena",
            target = MealPlanTarget.Free,
            summary = DaySummary(RoundedNutrients.ZERO, Targets.DEFAULT, Targets.DEFAULT.kcal),
            diet = DietPreferences(DietaryProfile.VEGAN),
        )

    @Test
    fun `the planner follows the setup and is built once per setup`() =
        runTest {
            planner.plan(request)
            setup = claude.copy(config = claude.config.copy(model = "claude-sonnet-5-5"))
            val proposal = planner.plan(request)
            planner.plan(request)

            assertThat(proposal.title).isEqualTo("claude-sonnet-5-5")
            assertThat(built.map { it.config.model }).containsExactly("claude-opus-5-5", "claude-sonnet-5-5").inOrder()
        }

    @Test
    fun `without a provider or key nothing is planned`() {
        for (missing in listOf(null, claude.copy(apiKey = null), claude.copy(apiKey = " "))) {
            setup = missing
            val error = assertThrows(EstimationException::class.java) { runBlocking { planner.plan(request) } }
            assertThat(error.reason).isEqualTo(EstimationErrorReason.NOT_CONFIGURED)
        }
        assertThat(built).isEmpty()
    }
}
