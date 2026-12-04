package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class OpenAiCompatibleClientTest {
    private val toolTurn =
        """
        {"choices":[{"finish_reason":"tool_calls","message":{"role":"assistant","content":null,"tool_calls":[
          {"id":"call_1","type":"function","function":{"name":"search_nutrition_db","arguments":"{\"queries\":[\"riso\"]}"}}
        ]}}]}
        """.trimIndent()
    private val finalTurn =
        """{"choices":[{"finish_reason":"stop","message":{"role":"assistant","content":"{\"title\":\"Riso\"}"}}],
        |"usage":{"prompt_tokens":1500,"completion_tokens":200,"prompt_tokens_details":{"cached_tokens":1000}}}
        """.trimMargin()

    @Test
    fun `tool calls round trip through tool messages`() =
        runTest {
            val provider = MockProvider(toolTurn, finalTurn)
            val client = OpenAiCompatibleClient(provider.http, "key", "some-model", "https://openrouter.ai/api/v1")
            val user = LlmMessage.User("riso", ImageInput("image/webp", "AAAA"))

            val first = client.complete(LlmRequest("system", listOf(user), tools = listOf(searchTool)))
            assertThat(
                first.toolCalls
                    .single()
                    .arguments["queries"]!!
                    .jsonArray
                    .single()
                    .jsonPrimitive.content,
            ).isEqualTo("riso")

            val results = LlmMessage.ToolResults(listOf(ToolResult("call_1", "search_nutrition_db", "[]")))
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
            assertThat(second.text).isEqualTo("""{"title":"Riso"}""")
            assertThat(second.usage).isEqualTo(TokenUsage(input = 500, output = 200, cachedInput = 1000))

            val body = provider.body(1)
            val messages = body["messages"]!!.jsonArray
            assertThat(
                messages.map { it.jsonObject["role"]!!.jsonPrimitive.content },
            ).containsExactly("system", "user", "assistant", "tool").inOrder()
            assertThat(messages[2]).isEqualTo(first.native)
            assertThat(messages[3].jsonObject["tool_call_id"]).isEqualTo(JsonPrimitive("call_1"))
            val image =
                messages[1]
                    .jsonObject["content"]!!
                    .jsonArray[1]
                    .jsonObject["image_url"]!!
                    .jsonObject["url"]!!
                    .jsonPrimitive.content
            assertThat(image).isEqualTo("data:image/webp;base64,AAAA")
            assertThat(body["tool_choice"]).isEqualTo(JsonPrimitive("none"))
            assertThat(body["response_format"]!!.jsonObject["json_schema"]!!.jsonObject["schema"]).isEqualTo(mealSchema)
            assertThat(provider.requests[1].headers["Authorization"]).isEqualTo("Bearer key")
            assertThat(provider.requests[1].url.toString()).isEqualTo("https://openrouter.ai/api/v1/chat/completions")
        }

    @Test
    fun `a local server without a key or schema support gets neither`() =
        runTest {
            val provider = MockProvider(finalTurn)
            OpenAiCompatibleClient(provider.http, null, "local", "http://10.0.0.2:8080/v1", structuredOutputs = false)
                .complete(LlmRequest("s", listOf(LlmMessage.User("x")), outputSchema = mealSchema))

            assertThat(provider.body()).doesNotContainKey("response_format")
            assertThat(provider.requests.single().headers["Authorization"]).isNull()
        }
}
