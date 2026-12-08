package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.ai.llm.TokenUsage
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import java.io.File

class EvalRunnerTest {
    private val answer =
        """{"meal_title":"Riso","items":[{"name":"riso","ref":"","weight_state":"COOKED","grams":200,
        |"per_100g":{"kcal":130,"protein":2.7,"carbs":28,"fat":0.3},"is_added_fat":false}]}
        """.trimMargin()

    private val noFoods =
        object : FoodSearch {
            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ): Map<String, List<FoodCandidate>> = emptyMap()

            override suspend fun find(id: String): FoodCandidate? = null
        }

    private val meal = GoldenMeal("riso", text = "riso", truth = Truth(260.0, 5.4, 56.0, 0.6))

    private var now = 0L
    private val clock = { now.also { now += 250_000_000L } }

    @Test
    fun `an answer becomes a case with latency and tokens`() =
        runTest {
            val llm = FakeLlm { LlmTurn(answer, emptyList(), StopReason.DONE, JsonObject(emptyMap()), TokenUsage(900, 100)) }

            val case = EvalRunner(llm, noFoods, branded = null, nanoTime = clock).run(meal, File("."))

            assertThat(case.error).isNull()
            assertThat(case.items!!.single().weightState).isEqualTo(WeightState.COOKED)
            assertThat(case.latencyMs).isEqualTo(250)
            assertThat(case.usage).isEqualTo(TokenUsage(900, 100))
        }

    @Test
    fun `a text meal goes to the fast model, whose tokens are counted apart`() =
        runTest {
            val primary = FakeLlm { error("a text meal never reaches the primary model") }
            val fast = FakeLlm { LlmTurn(answer, emptyList(), StopReason.DONE, JsonObject(emptyMap()), TokenUsage(300, 50)) }

            val case = EvalRunner(primary, noFoods, branded = null, fast = fast, nanoTime = clock).run(meal, File("."))

            assertThat(case.error).isNull()
            assertThat(case.usage).isEqualTo(TokenUsage(0, 0))
            assertThat(case.fastUsage).isEqualTo(TokenUsage(300, 50))
        }

    @Test
    fun `a provider failure is recorded, not thrown`() =
        runTest {
            val llm = FakeLlm { throw LlmException(LlmException.Kind.AUTH, "rejected") }

            val case = EvalRunner(llm, noFoods, branded = null, nanoTime = clock).run(meal, File("."))

            assertThat(case.items).isNull()
            assertThat(case.error).startsWith("AUTH")
        }

    private class FakeLlm(
        private val turn: () -> LlmTurn,
    ) : LlmClient {
        override suspend fun complete(request: LlmRequest): LlmTurn = turn()

        override suspend fun models(): List<String> = emptyList()
    }
}
