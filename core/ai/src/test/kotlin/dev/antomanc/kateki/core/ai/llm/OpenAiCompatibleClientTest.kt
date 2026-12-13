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

            val body = provider.body()
            assertThat(body).doesNotContainKey("response_format")
            val system =
                body["messages"]!!
                    .jsonArray[0]
                    .jsonObject["content"]!!
                    .jsonPrimitive.content
            assertThat(system).startsWith("s\n\n## Answer")
            assertThat(system).endsWith(mealSchema.toString())
            assertThat(provider.requests.single().headers["Authorization"]).isNull()
        }

    @Test
    fun `low effort reaches the reasoning models that accept it, and only those`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn, finalTurn)
            val request = LlmRequest("s", listOf(LlmMessage.User("x")), effort = Effort.LOW)

            OpenAiCompatibleClient(provider.http, "key", "subq-savant-1.4", "https://api.subq.ai/v1").complete(request)
            OpenAiCompatibleClient(provider.http, "key", "local-model", "http://localhost:8080/v1").complete(request)
            OpenAiCompatibleClient(
                provider.http,
                "key",
                "gpt-6-luna",
                "https://api.openai.com/v1",
            ).complete(request.copy(effort = Effort.DEFAULT))

            assertThat(provider.body(0)["reasoning_effort"]).isEqualTo(JsonPrimitive("low"))
            assertThat(provider.body(1)).doesNotContainKey("reasoning_effort")
            assertThat(provider.body(2)).doesNotContainKey("reasoning_effort")
        }

    @Test
    fun `native Luna uses a bounded structured text or photo request without tools`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn)
            val client = OpenAiCompatibleClient(provider.http, "key", "gpt-6-luna", "https://api.openai.com/v1")
            val text = LlmRequest("s", listOf(LlmMessage.User("tofu")), outputSchema = mealSchema, effort = Effort.LOW)
            val photo = listOf(LlmMessage.User("tofu", ImageInput("image/webp", "AAAA")))

            assertThat(client.complete(text).text).isEqualTo("""{"title":"Riso"}""")
            client.complete(text.copy(conversation = photo, effort = Effort.DEFAULT))

            assertThat(provider.requests[0].url.toString()).isEqualTo("https://api.openai.com/v1/chat/completions")
            assertThat(provider.body(0)["model"]).isEqualTo(JsonPrimitive("gpt-6-luna"))
            assertThat(provider.body(0)["reasoning_effort"]).isEqualTo(JsonPrimitive("low"))
            for (index in 0..1) {
                val body = provider.body(index)
                assertThat(body["max_completion_tokens"]).isEqualTo(JsonPrimitive(text.maxOutputTokens))
                assertThat(body["response_format"]!!.jsonObject["json_schema"]!!.jsonObject["schema"]).isEqualTo(mealSchema)
                assertThat(body).doesNotContainKey("tools")
            }
            assertThat(provider.body(1)).doesNotContainKey("reasoning_effort")
            val content =
                provider
                    .body(1)["messages"]!!
                    .jsonArray[1]
                    .jsonObject["content"]!!
                    .jsonArray
            assertThat(content[1].jsonObject["image_url"]!!.jsonObject["url"]).isEqualTo(JsonPrimitive("data:image/webp;base64,AAAA"))
        }

    @Test
    fun `Luna requires no reasoning only when this adapter declares tools`() =
        runTest {
            val provider = MockProvider(toolTurn)
            val request = LlmRequest("s", listOf(LlmMessage.User("x")), tools = listOf(searchTool), effort = Effort.LOW)

            val result = OpenAiCompatibleClient(provider.http, "key", "gpt-6-luna", "https://api.openai.com/v1").complete(request)

            assertThat(result.stop).isEqualTo(StopReason.TOOL_CALLS)
            assertThat(provider.body()["reasoning_effort"]).isEqualTo(JsonPrimitive("none"))
        }

    @Test
    fun `selected OpenRouter Luna and Hydrogen aliases retain their names and use low text effort`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn)
            val models = listOf("openai/gpt-6-luna", "google/gemini-4-hydrogen")
            val request = LlmRequest("s", listOf(LlmMessage.User("x")), effort = Effort.LOW)
            models.forEach { model ->
                OpenAiCompatibleClient(provider.http, "key", model, "https://openrouter.ai/api/v1").complete(request)
            }

            models.forEachIndexed { index, model ->
                assertThat(provider.body(index)["model"]).isEqualTo(JsonPrimitive(model))
                assertThat(provider.body(index)["reasoning_effort"]).isEqualTo(JsonPrimitive("low"))
            }
            assertThat(provider.body(0)["max_completion_tokens"]).isEqualTo(JsonPrimitive(request.maxOutputTokens))
            assertThat(provider.body(1)).doesNotContainKey("max_completion_tokens")
        }
}
