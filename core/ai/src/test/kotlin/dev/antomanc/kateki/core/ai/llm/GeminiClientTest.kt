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
            val client = GeminiClient(provider.http, "key", "gemini-4-hydrogen")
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
            val provider = MockProvider("""{"models":[{"name":"models/gemini-4-hydrogen"}]}""")
            assertThat(GeminiClient(provider.http, "key", "m").models()).containsExactly("gemini-4-hydrogen")
        }

    @Test
    fun `low effort becomes a low thinking level from Gemini 3 on`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn, finalTurn)
            val low = LlmRequest("s", listOf(LlmMessage.User("x")), effort = Effort.LOW)
            GeminiClient(provider.http, "key", "gemini-4-hydrogen").complete(low)
            GeminiClient(provider.http, "key", "gemini-4-hydrogen").complete(low.copy(effort = Effort.DEFAULT))
            GeminiClient(provider.http, "key", "gemini-2.5-flash").complete(low)

            assertThat(provider.body(0)["generation_config"]!!.jsonObject["thinking_level"]).isEqualTo(JsonPrimitive("low"))
            assertThat(provider.body(1)["generation_config"]!!.jsonObject).doesNotContainKey("thinking_level")
            assertThat(provider.body(2)["generation_config"]!!.jsonObject).doesNotContainKey("thinking_level")
        }

    @Test
    fun `Hydrogen photo uses stateless image and structured output wire format with default thinking`() =
        runTest {
            val provider = MockProvider(finalTurn)
            val user = LlmMessage.User("tofu", ImageInput("image/webp", "AAAA"))
            val request = LlmRequest("s", listOf(user), outputSchema = mealSchema)
            val result = GeminiClient(provider.http, "key", "gemini-4-hydrogen").complete(request)

            val body = provider.body()
            val content =
                body["input"]!!
                    .jsonArray
                    .single()
                    .jsonObject["content"]!!
                    .jsonArray
            assertThat(body["model"]).isEqualTo(JsonPrimitive("gemini-4-hydrogen"))
            assertThat(body["store"]).isEqualTo(JsonPrimitive(false))
            assertThat(body["response_format"]!!.jsonObject["mime_type"]).isEqualTo(JsonPrimitive("application/json"))
            assertThat(body["response_format"]!!.jsonObject["schema"]).isEqualTo(mealSchema)
            assertThat(body["generation_config"]!!.jsonObject).doesNotContainKey("thinking_level")
            assertThat(content[1].jsonObject["mime_type"]).isEqualTo(JsonPrimitive("image/webp"))
            assertThat(content[1].jsonObject["data"]).isEqualTo(JsonPrimitive("AAAA"))
            assertThat(provider.requests.single().headers["Api-Revision"]).isEqualTo("2026-05-20")
            assertThat(result.text).isEqualTo("""{"title":"Tofu"}""")
        }

    @Test
    fun `Hydrogen counts thought tokens as output and separates cached input`() =
        runTest {
            val withUsage =
                finalTurn.dropLast(1) +
                    ""","usage":{"total_input_tokens":4200,"total_cached_tokens":4096,""" +
                    """"total_output_tokens":30,"total_thought_tokens":80}""" +
                    "}"
            val provider = MockProvider(withUsage, finalTurn)
            val client = GeminiClient(provider.http, "key", "gemini-4-hydrogen")
            val request = LlmRequest("s", listOf(LlmMessage.User("x")))

            assertThat(client.complete(request).usage).isEqualTo(TokenUsage(input = 104, output = 110, cachedInput = 4096))
            assertThat(client.complete(request).usage).isNull()
        }
}
