package dev.antomanc.kateki.core.ai.llm

import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Gemini through the Interactions API (`POST /v1beta/interactions`), stateless (`store: false`):
 * nothing is kept on Google's side, so the model's steps (thoughts and their signatures,
 * function calls) are sent back exactly as received on the second request. [Effort.LOW] becomes
 * `thinking_level: "low"` on the models that accept it; otherwise thinking stays on the model's default.
 */
class GeminiClient(
    private val http: HttpClient,
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LlmClient {
    override suspend fun complete(request: LlmRequest): LlmTurn {
        val headers = authHeaders() + ("Api-Revision" to API_REVISION)
        return http.postJson("${baseUrl.trimEnd('/')}/v1beta/interactions", body(request), headers).readTurn(::parse)
    }

    override suspend fun models(): List<String> =
        http
            .getJson("${baseUrl.trimEnd('/')}/v1beta/models?pageSize=$MODELS_PAGE", authHeaders())
            .modelIds("models", "name", "models/")

    private fun authHeaders() = mapOf("x-goog-api-key" to apiKey)

    internal fun body(request: LlmRequest): JsonObject =
        buildJsonObject {
            put("model", model)
            put("store", false)
            put("system_instruction", request.system)
            put("input", steps(request.conversation))
            if (request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    request.tools.forEach { spec ->
                        addJsonObject {
                            put("type", "function")
                            put("name", spec.name)
                            put("description", spec.description)
                            put("parameters", spec.parameters)
                        }
                    }
                }
            }
            request.outputSchema?.let { schema ->
                putJsonObject("response_format") {
                    put("type", "text")
                    put("mime_type", "application/json")
                    put("schema", schema)
                }
            }
            putJsonObject("generation_config") {
                put("max_output_tokens", request.maxOutputTokens)
                if (request.effort == Effort.LOW && acceptsThinkingLevel(model)) put("thinking_level", "low")
                if (request.tools.isNotEmpty()) put("tool_choice", if (request.toolsEnabled) "auto" else "none")
            }
        }

    private fun steps(conversation: List<LlmMessage>): JsonArray =
        buildJsonArray {
            conversation.forEach { message ->
                when (message) {
                    is LlmMessage.User -> {
                        addJsonObject {
                            put("type", "user_input")
                            putJsonArray("content") {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", message.text)
                                }
                                message.image?.let { image ->
                                    addJsonObject {
                                        put("type", "image")
                                        put("data", image.base64)
                                        put("mime_type", image.mimeType)
                                    }
                                }
                            }
                        }
                    }

                    is LlmMessage.Model -> {
                        message.turn.native.jsonArray
                            .forEach { add(it) }
                    }

                    is LlmMessage.ToolResults -> {
                        message.results.forEach { result ->
                            addJsonObject {
                                put("type", "function_result")
                                put("name", result.name)
                                put("call_id", result.callId)
                                putJsonArray("result") {
                                    addJsonObject {
                                        put("type", "text")
                                        put("text", result.content)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun parse(response: JsonObject): LlmTurn {
        val steps = response["steps"]?.jsonArray ?: JsonArray(emptyList())
        val calls = mutableListOf<ToolCall>()
        var text = ""
        steps.forEach { element ->
            val step = element.jsonObject
            when (step["type"]?.jsonPrimitive?.contentOrNull) {
                "function_call" -> {
                    calls +=
                        ToolCall(
                            id = step.string("id"),
                            name = step.string("name"),
                            arguments = step["arguments"]?.jsonObject ?: JsonObject(emptyMap()),
                        )
                }

                // The final answer is the last model output; earlier ones are interim notes.
                "model_output" -> {
                    text = textOf(step)
                }
            }
        }
        val stop =
            when (response["status"]?.jsonPrimitive?.contentOrNull) {
                "requires_action" -> StopReason.TOOL_CALLS
                "incomplete", "requires_continuation" -> StopReason.TRUNCATED
                "failed", "cancelled" -> throw LlmException(LlmException.Kind.SERVER, "Gemini could not complete the request")
                else -> if (calls.isNotEmpty()) StopReason.TOOL_CALLS else StopReason.DONE
            }
        return LlmTurn(text = text, toolCalls = calls, stop = stop, native = steps, usage = usage(response["usage"] as? JsonObject))
    }

    /** Google bills visible output and thinking at the same rate, but reports them separately. */
    private fun usage(usage: JsonObject?): TokenUsage? {
        fun count(key: String) = (usage?.get(key) as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0L }

        val input = count("total_input_tokens") ?: return null
        val output = count("total_output_tokens") ?: return null
        val thinking = count("total_thought_tokens") ?: 0L
        val cached = count("total_cached_tokens")?.coerceAtMost(input) ?: 0L
        return TokenUsage(input = input - cached, output = output + thinking, cachedInput = cached)
    }

    private fun textOf(step: JsonObject): String =
        step["content"]
            ?.jsonArray
            ?.mapNotNull { part -> part.jsonObject.takeIf { it.string("type") == "text" }?.string("text") }
            ?.joinToString("")
            .orEmpty()

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"

        /** Pins the request and response shapes this adapter was written against. */
        const val API_REVISION = "2026-05-20"
        private const val MODELS_PAGE = 200

        /** `thinking_level` exists from Gemini 3 on; older models take a token budget instead, and are left alone. */
        internal fun acceptsThinkingLevel(model: String): Boolean = THINKING_LEVEL_MODELS.containsMatchIn(model)

        private val THINKING_LEVEL_MODELS = Regex("^gemini-([3-9]|[1-9][0-9])")
    }
}
