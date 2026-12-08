package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class AnthropicClientTest {
    private val toolTurn =
        """
        {"content":[
          {"type":"thinking","thinking":"","signature":"sig"},
          {"type":"tool_use","id":"toolu_1","name":"search_nutrition_db","input":{"queries":["pasta"]}}
        ],"stop_reason":"tool_use"}
        """.trimIndent()
    private val finalTurn =
        """{"content":[{"type":"text","text":"{\"title\":\"Pasta\"}"}],"stop_reason":"end_turn",
        |"usage":{"input_tokens":900,"cache_creation_input_tokens":100,"cache_read_input_tokens":2000,"output_tokens":300}}
        """.trimMargin()

    @Test
    fun `a tool turn is parsed and echoed back whole with the results in one message`() =
        runTest {
            val provider = MockProvider(toolTurn, finalTurn)
            val client = AnthropicClient(provider.http, "key", "claude-opus-5-5")
            val user = LlmMessage.User("pasta al pesto", ImageInput("image/webp", "AAAA"))

            val first = client.complete(LlmRequest("system", listOf(user), tools = listOf(searchTool)))
            assertThat(first.stop).isEqualTo(StopReason.TOOL_CALLS)
            assertThat(
                first.toolCalls
                    .single()
                    .arguments["queries"]!!
                    .jsonArray
                    .single()
                    .jsonPrimitive.content,
            ).isEqualTo("pasta")

            val results = LlmMessage.ToolResults(listOf(ToolResult("toolu_1", "search_nutrition_db", "[]")))
            val second =
                client.complete(
                    LlmRequest(
                        "system",
                        listOf(user, LlmMessage.Model(first), results),
                        tools = listOf(searchTool),
                        toolsEnabled = false,
                        outputSchema = mealSchema,
                    ),
                )
            assertThat(second.text).isEqualTo("""{"title":"Pasta"}""")
            assertThat(second.stop).isEqualTo(StopReason.DONE)
            assertThat(first.usage).isNull()
            assertThat(second.usage).isEqualTo(TokenUsage(input = 1000, output = 300, cachedInput = 2000))

            val body = provider.body(1)
            val messages = body["messages"]!!.jsonArray
            assertThat(messages[1].jsonObject["content"]).isEqualTo(first.native)
            assertThat(
                messages[2]
                    .jsonObject["content"]!!
                    .jsonArray
                    .single()
                    .jsonObject["type"],
            ).isEqualTo(JsonPrimitive("tool_result"))
            assertThat(body["tool_choice"]!!.jsonObject["type"]).isEqualTo(JsonPrimitive("none"))
            val outputConfig = body["output_config"]!!.jsonObject
            assertThat(outputConfig["format"]!!.jsonObject["schema"]).isEqualTo(mealSchema)
            // The default effort stays the model's own: only a request asking for low effort sets it.
            assertThat(outputConfig).doesNotContainKey("effort")
            assertThat(body["fallbacks"]).isEqualTo(JsonPrimitive("default"))
            assertThat(provider.requests[1].headers["anthropic-beta"]).isEqualTo(AnthropicClient.SERVER_FALLBACK_BETA)
            assertThat(provider.requests[1].headers["x-api-key"]).isEqualTo("key")
            val tool = body["tools"]!!.jsonArray.single().jsonObject
            assertThat(tool["strict"]).isEqualTo(JsonPrimitive(true))
        }

    @Test
    fun `the image goes before the text`() =
        runTest {
            val provider = MockProvider(finalTurn)
            AnthropicClient(provider.http, "key", "claude-opus-5-5")
                .complete(LlmRequest("s", listOf(LlmMessage.User("x", ImageInput("image/webp", "AAAA")))))

            val content =
                provider
                    .body()["messages"]!!
                    .jsonArray[0]
                    .jsonObject["content"]!!
                    .jsonArray
            assertThat(content.map { (it as JsonObject)["type"]!!.jsonPrimitive.content }).containsExactly("image", "text").inOrder()
        }

    @Test
    fun `low effort reaches the models that accept it`() =
        runTest {
            val provider = MockProvider(finalTurn, finalTurn)
            val request = LlmRequest("s", listOf(LlmMessage.User("x")), effort = Effort.LOW)
            AnthropicClient(provider.http, "key", "claude-opus-5-5").complete(request)
            AnthropicClient(provider.http, "key", "claude-haiku-4-5").complete(request)

            assertThat(provider.body(0)["output_config"]!!.jsonObject["effort"]).isEqualTo(JsonPrimitive("low"))
            assertThat(provider.body(1)["output_config"]!!.jsonObject).doesNotContainKey("effort")
        }

    @Test
    fun `older models get neither effort nor fallbacks`() =
        runTest {
            val provider = MockProvider(finalTurn)
            AnthropicClient(provider.http, "key", "claude-haiku-4-5").complete(LlmRequest("s", listOf(LlmMessage.User("x"))))

            val body = provider.body()
            assertThat(body["output_config"]!!.jsonObject).doesNotContainKey("effort")
            assertThat(body).doesNotContainKey("fallbacks")
            assertThat(provider.requests.single().headers["anthropic-beta"]).isNull()
        }

    @Test
    fun `a rejected key is an auth error`() =
        runTest {
            val provider =
                MockProvider(
                    """{"error":{"type":"authentication_error","message":"invalid x-api-key"}}""",
                    status = HttpStatusCode.Unauthorized,
                )
            val client = AnthropicClient(provider.http, "bad", "claude-opus-5-5")

            val error = runCatching { client.complete(LlmRequest("s", listOf(LlmMessage.User("x")))) }.exceptionOrNull()

            assertThat(error).isInstanceOf(LlmException::class.java)
            assertThat((error as LlmException).kind).isEqualTo(LlmException.Kind.AUTH)
            assertThat(error.message).contains("invalid x-api-key")
        }

    @Test
    fun `models are listed by id`() =
        runTest {
            val provider = MockProvider("""{"data":[{"id":"claude-opus-5-5"},{"id":"claude-haiku-5-5"}]}""")
            assertThat(AnthropicClient(provider.http, "key", "m").models()).containsExactly("claude-opus-5-5", "claude-haiku-5-5")
        }
}
