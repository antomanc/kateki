package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Test

class GeminiClientTest {
    private val toolTurn =
        """
        {"status":"requires_action","steps":[
          {"type":"thought","signature":"opaque"},
          {"type":"function_call","id":"fc_1","name":"search_nutrition_db","arguments":{"queries":["tofu"]}}
        ]}
        """.trimIndent()
    private val finalTurn =
        """{"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":"{\"title\":"},{"type":"text","text":"\"Tofu\"}"}]}]}"""

    @Test
    fun `steps are echoed exactly and results answer each call`() =
        runTest {
            val provider = MockProvider(toolTurn, finalTurn)
            val client = GeminiClient(provider.http, "key", "gemini-3.8-flash")
            val user = LlmMessage.User("tofu", ImageInput("image/webp", "AAAA"))

            val first = client.complete(LlmRequest("system", listOf(user), tools = listOf(searchTool)))
            assertThat(first.stop).isEqualTo(StopReason.TOOL_CALLS)
            assertThat(first.toolCalls.single().id).isEqualTo("fc_1")

            val results = LlmMessage.ToolResults(listOf(ToolResult("fc_1", "search_nutrition_db", "[]")))
            val second =
                client.complete(
                    LlmRequest(
                        "system",
                        listOf(user, LlmMessage.Model(first), results),
                        listOf(searchTool),
                        toolsEnabled = false,
                        outputSchema = mealSchema,
                    ),
                )
            assertThat(second.text).isEqualTo("""{"title":"Tofu"}""")

            val body = provider.body(1)
            val input = body["input"]!!.jsonArray
            assertThat(input.map { it.jsonObject["type"] })
                .containsExactly(
                    JsonPrimitive("user_input"),
                    JsonPrimitive("thought"),
                    JsonPrimitive("function_call"),
                    JsonPrimitive("function_result"),
                ).inOrder()
            assertThat(input[1]).isEqualTo(first.native.jsonArray[0])
            assertThat(input[3].jsonObject["call_id"]).isEqualTo(JsonPrimitive("fc_1"))
            assertThat(body["store"]).isEqualTo(JsonPrimitive(false))
            assertThat(body["system_instruction"]).isEqualTo(JsonPrimitive("system"))
            assertThat(body["generation_config"]!!.jsonObject["tool_choice"]).isEqualTo(JsonPrimitive("none"))
            assertThat(body["response_format"]!!.jsonObject["schema"]).isEqualTo(mealSchema)
            assertThat(provider.requests[1].headers["x-goog-api-key"]).isEqualTo("key")
            assertThat(provider.requests[1].url.encodedPath).isEqualTo("/v1beta/interactions")
        }

    @Test
    fun `model names lose their prefix`() =
        runTest {
            val provider = MockProvider("""{"models":[{"name":"models/gemini-3.8-flash"}]}""")
            assertThat(GeminiClient(provider.http, "key", "m").models()).containsExactly("gemini-3.8-flash")
        }

    @Test
    fun `low effort becomes a low thinking level from Gemini 3 on`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn, finalTurn)
            val low = LlmRequest("s", listOf(LlmMessage.User("x")), effort = Effort.LOW)
            GeminiClient(provider.http, "key", "gemini-3.8-flash").complete(low)
            GeminiClient(provider.http, "key", "gemini-3.8-flash").complete(low.copy(effort = Effort.DEFAULT))
            GeminiClient(provider.http, "key", "gemini-2.5-flash").complete(low)

            assertThat(provider.body(0)["generation_config"]!!.jsonObject["thinking_level"]).isEqualTo(JsonPrimitive("low"))
            assertThat(provider.body(1)["generation_config"]!!.jsonObject).doesNotContainKey("thinking_level")
            assertThat(provider.body(2)["generation_config"]!!.jsonObject).doesNotContainKey("thinking_level")
        }
}
