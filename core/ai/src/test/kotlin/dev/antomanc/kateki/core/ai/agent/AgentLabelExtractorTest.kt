package dev.antomanc.kateki.core.ai.agent

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Nutrient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentLabelExtractorTest {
    private val photo = ImageInput("image/webp", "AAAA")

    private class ScriptedLlm(
        private val turn: () -> LlmTurn,
    ) : LlmClient {
        val requests = mutableListOf<LlmRequest>()

        override suspend fun complete(request: LlmRequest): LlmTurn {
            requests += request
            return turn()
        }

        override suspend fun models() = emptyList<String>()
    }

    private fun answer(json: String) = LlmTurn(json, emptyList(), StopReason.DONE, JsonArray(emptyList()))

    private fun extractor(
        llm: LlmClient,
        image: ImageInput? = photo,
    ) = AgentLabelExtractor(llm, Language.IT, photos = { image })

    private fun label(macros: String) =
        """{"readable":true,"name":"Yogurt greco","brand":"Fage","column_grams":100,$macros,
        "nutrients":[{"key":"salt","amount":0.1},{"key":"sugars","amount":3}],"serving_grams":170,"diet_class":"VEGETARIAN"}"""

    @Test
    fun `one multimodal call reads the label, with the schema and no tools`() =
        runTest {
            val llm = ScriptedLlm { answer(label(""""kcal":54,"protein":10.3,"carbs":3,"fat":0""")) }

            val read = extractor(llm).extract("file:///label.webp")

            val request = llm.requests.single()
            assertThat(request.tools).isEmpty()
            assertThat(request.outputSchema).isEqualTo(LabelSchema.schema)
            assertThat(request.effort).isEqualTo(Effort.DEFAULT)
            assertThat((request.conversation.single() as LlmMessage.User).image).isSameInstanceAs(photo)
            assertThat(request.system).contains("Italian")
            assertThat(request.system).contains("saturated_fat (g)")
            assertThat(read.per100g.kcal).isEqualTo(54.0)
            assertThat(read.servingGrams).isEqualTo(170.0)
            assertThat(read.micronutrientsPer100g[Nutrient.SODIUM]).isWithin(1e-9).of(40.0)
        }

    @Test
    fun `energy far from the macros is normalized as for Open Food Facts`() =
        runTest {
            val llm = ScriptedLlm { answer(label(""""kcal":540,"protein":10,"carbs":3,"fat":0""")) }

            assertThat(extractor(llm).extract("x").per100g.kcal).isWithin(1e-9).of(52.0)
        }

    @Test
    fun `impossible macros, an unreadable label or photo, and provider failures all fail`() {
        val impossible = ScriptedLlm { answer(label(""""kcal":500,"protein":60,"carbs":40,"fat":20""")) }
        val unreadable = ScriptedLlm { answer("""{"readable":false,"name":"","column_grams":0}""") }
        val refused = ScriptedLlm { LlmTurn("", emptyList(), StopReason.REFUSED, JsonArray(emptyList())) }
        val unauthorized = ScriptedLlm { throw LlmException(LlmException.Kind.AUTH, "bad key") }
        val cases =
            listOf(
                extractor(impossible) to EstimationErrorReason.UNREADABLE,
                extractor(unreadable) to EstimationErrorReason.UNREADABLE,
                extractor(unreadable, image = null) to EstimationErrorReason.UNREADABLE,
                extractor(refused) to EstimationErrorReason.PROVIDER,
                extractor(unauthorized) to EstimationErrorReason.AUTH,
            )
        for ((extractor, reason) in cases) {
            val error = assertThrows(EstimationException::class.java) { runBlocking { extractor.extract("x") } }
            assertThat(error.reason).isEqualTo(reason)
        }
        assertThat(unreadable.requests).hasSize(1)
    }
}
