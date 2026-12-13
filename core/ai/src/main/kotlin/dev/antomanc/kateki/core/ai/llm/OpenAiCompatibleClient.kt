package dev.antomanc.kateki.core.ai.llm

import io.ktor.client.HttpClient
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 * Any server speaking the OpenAI Chat Completions format (`POST {baseUrl}/chat/completions`):
 * OpenAI, OpenRouter, and self-hosted or local runtimes. [structuredOutputs] sends a strict JSON
 * schema; turn it off for servers that do not support `response_format: json_schema`, and the
 * schema is written into the system prompt instead. [apiKey] is optional for local servers.
 * [Effort.LOW] requests less reasoning on models with that wire parameter. Luna needs effort
 * "none" for Chat Completions with tools (the meal pipeline uses no tools).
 */
class OpenAiCompatibleClient(
    private val http: HttpClient,
    private val apiKey: String?,
    private val model: String,
    private val baseUrl: String,
    private val structuredOutputs: Boolean = true,
) : LlmClient {
    override suspend fun complete(request: LlmRequest): LlmTurn =
        http.postJson("${baseUrl.trimEnd('/')}/chat/completions", body(request), authHeaders()).readTurn(::parse)

    override suspend fun models(): List<String> =
        http
            .getJson("${baseUrl.trimEnd('/')}/models", authHeaders())
            .modelIds("data", "id")

    private fun authHeaders(): Map<String, String> =
        apiKey
            ?.takeIf {
                it.isNotBlank()
            }?.let { mapOf("Authorization" to "Bearer $it") }
            .orEmpty()

    internal fun body(request: LlmRequest): JsonObject =
        buildJsonObject {
            put("model", model)
            put("messages", messages(request))
            reasoningEffort(request)?.let { put("reasoning_effort", it) }
            if (model in BOUNDED_COMPLETION_MODELS) put("max_completion_tokens", request.maxOutputTokens)
            if (request.tools.isNotEmpty()) {
                putJsonArray("tools") {
                    request.tools.forEach { spec ->
                        addJsonObject {
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", spec.name)
                                put("description", spec.description)
                                put("parameters", spec.parameters)
                                if (structuredOutputs) put("strict", true)
                            }
                        }
                    }
                }
                put("tool_choice", if (request.toolsEnabled) "auto" else "none")
            }
            if (structuredOutputs) {
                request.outputSchema?.let { schema ->
                    putJsonObject("response_format") {
                        put("type", "json_schema")
                        putJsonObject("json_schema") {
                            put("name", SCHEMA_NAME)
                            put("strict", true)
                            put("schema", schema)
                        }
                    }
                }
            }
        }

    private fun reasoningEffort(request: LlmRequest): String? =
        when {
            request.tools.isNotEmpty() && model in LUNA_CHAT_MODELS -> "none"
            request.effort == Effort.LOW && acceptsReasoningEffort(model) -> "low"
            else -> null
        }

    private fun messages(request: LlmRequest): JsonArray =
        buildJsonArray {
            addJsonObject {
                put("role", "system")
                put("content", system(request))
            }
            request.conversation.forEach { message ->
                when (message) {
                    is LlmMessage.User -> {
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("content") {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", message.text)
                                }
                                message.image?.let { image ->
                                    addJsonObject {
                                        put("type", "image_url")
                                        putJsonObject("image_url") { put("url", "data:${image.mimeType};base64,${image.base64}") }
                                    }
                                }
                            }
                        }
                    }

                    is LlmMessage.Model -> {
                        add(message.turn.native)
                    }

                    is LlmMessage.ToolResults -> {
                        message.results.forEach { result ->
                            addJsonObject {
                                put("role", "tool")
                                put("tool_call_id", result.callId)
                                put("content", result.content)
                            }
                        }
                    }
                }
            }
        }

    private fun system(request: LlmRequest): String {
        val schema = request.outputSchema?.takeUnless { structuredOutputs } ?: return request.system
        return request.system + SCHEMA_PROMPT + schema
    }

    private fun parse(response: JsonObject): LlmTurn {
        val choice =
            response["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw LlmException(LlmException.Kind.MALFORMED, "The response has no choices")
        val message = choice["message"]?.jsonObject ?: JsonObject(emptyMap())
        val calls =
            message["tool_calls"]
                ?.jsonArray
                ?.map { element ->
                    val call = element.jsonObject
                    val function = call["function"]?.jsonObject ?: JsonObject(emptyMap())
                    ToolCall(id = call.string("id"), name = function.string("name"), arguments = arguments(function.string("arguments")))
                }.orEmpty()
        val stop =
            when (choice["finish_reason"]?.jsonPrimitive?.contentOrNull) {
                "tool_calls" -> StopReason.TOOL_CALLS
                "length" -> StopReason.TRUNCATED
                "content_filter" -> StopReason.REFUSED
                else -> if (calls.isNotEmpty()) StopReason.TOOL_CALLS else StopReason.DONE
            }
        val text = (message["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        return LlmTurn(text = text, toolCalls = calls, stop = stop, native = message, usage = usage(response["usage"]))
    }

    /** `prompt_tokens` includes the cached ones, reported apart in `prompt_tokens_details`. */
    private fun usage(element: JsonElement?): TokenUsage? {
        val usage = element as? JsonObject ?: return null
        val prompt = (usage["prompt_tokens"] as? JsonPrimitive)?.longOrNull ?: return null
        val completion = (usage["completion_tokens"] as? JsonPrimitive)?.longOrNull ?: 0L
        val cached = ((usage["prompt_tokens_details"] as? JsonObject)?.get("cached_tokens") as? JsonPrimitive)?.longOrNull ?: 0L
        return TokenUsage(input = prompt - cached, output = completion, cachedInput = cached)
    }

    /** Arguments arrive as a JSON string; a malformed one becomes an empty object the engine reports back. */
    private fun arguments(raw: String): JsonObject =
        try {
            WireJson.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject
        } catch (_: SerializationException) {
            JsonObject(emptyMap())
        } catch (_: IllegalArgumentException) {
            JsonObject(emptyMap())
        }

    internal companion object {
        const val SCHEMA_NAME = "meal_estimate"

        private val SCHEMA_PROMPT =
            listOf("", "", "## Answer", "Answer with only a JSON object that follows this JSON schema, no prose:", "").joinToString("\n")

        private val LUNA_CHAT_MODELS = setOf("gpt-6-luna", "openai/gpt-6-luna")
        private val BOUNDED_COMPLETION_MODELS = LUNA_CHAT_MODELS + "gpt-6.1-terra"
        private val REASONING_MODELS = BOUNDED_COMPLETION_MODELS + "google/gemini-4-hydrogen"
        private val LEGACY_REASONING_MODELS = Regex("^(o[1-9]|gpt-5|subq-savant)")

        private fun acceptsReasoningEffort(model: String): Boolean =
            model in REASONING_MODELS || LEGACY_REASONING_MODELS.containsMatchIn(model)
    }
}
