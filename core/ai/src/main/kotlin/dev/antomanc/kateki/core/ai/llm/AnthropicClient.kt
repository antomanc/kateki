package dev.antomanc.kateki.core.ai.llm

import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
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
 * Claude through the Messages API (`POST /v1/messages`). Thinking is left on its model default
 * (adaptive on current models), and a model turn is echoed back whole so its thinking blocks
 * stay valid on the second request.
 */
class AnthropicClient(
    private val http: HttpClient,
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : LlmClient {
    override suspend fun complete(request: LlmRequest): LlmTurn {
        val headers =
            buildMap {
                putAll(authHeaders())
                if (supportsServerFallback(model)) put("anthropic-beta", SERVER_FALLBACK_BETA)
            }
        val response = http.postJson("${baseUrl.trimEnd('/')}/v1/messages", body(request), headers)
        return response.readTurn(::parse)
    }

    override suspend fun models(): List<String> =
        http
            .getJson("${baseUrl.trimEnd('/')}/v1/models?limit=$MODELS_PAGE", authHeaders())["data"]
            ?.jsonArray
            ?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
            .orEmpty()

    private fun authHeaders() = mapOf("x-api-key" to apiKey, "anthropic-version" to API_VERSION)

    internal fun body(request: LlmRequest): JsonObject =
        buildJsonObject {
            put("model", model)
            put("max_tokens", request.maxOutputTokens)
            put("system", request.system)
            // Caches the system prompt, tools and first message for the grounding turn.
            putJsonObject("cache_control") { put("type", "ephemeral") }
            put("messages", messages(request.conversation))
            if (request.tools.isNotEmpty()) {
                putJsonArray("tools") { request.tools.forEach { add(tool(it)) } }
                if (!request.toolsEnabled) putJsonObject("tool_choice") { put("type", "none") }
            }
            putJsonObject("output_config") {
                // Low only where asked (text reads, matching): photo reads keep the model's own default.
                if (request.effort == Effort.LOW && supportsEffort(model)) put("effort", LOW_EFFORT)
                request.outputSchema?.let { schema ->
                    putJsonObject("format") {
                        put("type", "json_schema")
                        put("schema", schema)
                    }
                }
            }
            if (supportsServerFallback(model)) put("fallbacks", "default")
        }

    private fun messages(conversation: List<LlmMessage>): JsonArray =
        buildJsonArray {
            conversation.forEach { message ->
                when (message) {
                    is LlmMessage.User -> {
                        addJsonObject {
                            put("role", "user")
                            putJsonArray("content") {
                                message.image?.let { image ->
                                    addJsonObject {
                                        put("type", "image")
                                        putJsonObject("source") {
                                            put("type", "base64")
                                            put("media_type", image.mimeType)
                                            put("data", image.base64)
                                        }
                                    }
                                }
                                addJsonObject {
                                    put("type", "text")
                                    put("text", message.text)
                                }
                            }
                        }
                    }

                    is LlmMessage.Model -> {
                        addJsonObject {
                            put("role", "assistant")
                            put("content", message.turn.native)
                        }
                    }

                    is LlmMessage.ToolResults -> {
                        addJsonObject {
                            put("role", "user")
                            // All results of one turn go back in a single message.
                            putJsonArray("content") {
                                message.results.forEach { result ->
                                    addJsonObject {
                                        put("type", "tool_result")
                                        put("tool_use_id", result.callId)
                                        put("content", result.content)
                                        if (result.isError) put("is_error", true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun tool(spec: ToolSpec) =
        buildJsonObject {
            put("name", spec.name)
            put("description", spec.description)
            put("input_schema", spec.parameters)
            put("strict", true)
        }

    private fun parse(response: JsonObject): LlmTurn {
        val content = response["content"]?.jsonArray ?: JsonArray(emptyList())
        val text = StringBuilder()
        val calls = mutableListOf<ToolCall>()
        content.forEach { element ->
            val block = element.jsonObject
            when (block["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> {
                    text.append(block["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                }

                "tool_use" -> {
                    calls +=
                        ToolCall(
                            id = block.string("id"),
                            name = block.string("name"),
                            arguments = block["input"]?.jsonObject ?: JsonObject(emptyMap()),
                        )
                }
            }
        }
        val stop =
            when (response["stop_reason"]?.jsonPrimitive?.contentOrNull) {
                "tool_use" -> StopReason.TOOL_CALLS
                "max_tokens" -> StopReason.TRUNCATED
                "refusal" -> StopReason.REFUSED
                else -> StopReason.DONE
            }
        return LlmTurn(text = text.toString(), toolCalls = calls, stop = stop, native = content, usage = usage(response["usage"]))
    }

    /** Cache writes are billed as input here; cache reads are the cheap part. */
    private fun usage(element: JsonElement?): TokenUsage? {
        val usage = element as? JsonObject ?: return null

        fun count(key: String) = (usage[key] as? JsonPrimitive)?.longOrNull ?: 0L
        return TokenUsage(
            input = count("input_tokens") + count("cache_creation_input_tokens"),
            output = count("output_tokens"),
            cachedInput = count("cache_read_input_tokens"),
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.anthropic.com"
        const val API_VERSION = "2026-10-21"
        const val SERVER_FALLBACK_BETA = "server-side-fallback-2026-07-01"

        /**
         * What [Effort.LOW] becomes. The eval measured low effort as faster and no less accurate
         * on text reads and matching, and worse on photo portions, which keep the default.
         */
        private const val LOW_EFFORT = "low"
        private const val MODELS_PAGE = 100

        /** Effort is accepted from the 4.5 Opus generation on, and on every 5.x model. */
        internal fun supportsEffort(model: String): Boolean = EFFORT_MODELS.containsMatchIn(model)

        /** Models that take `fallbacks: "default"`: on a policy decline the API retries on a fallback model. */
        internal fun supportsServerFallback(model: String): Boolean = model in SERVER_FALLBACK_MODELS

        private val EFFORT_MODELS = Regex("^claude-(opus-4-[5-9]|opus-5|sonnet-4-6|sonnet-5|haiku-5|fable|mythos)")
        private val SERVER_FALLBACK_MODELS =
            setOf("claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")
    }
}

internal fun JsonObject.string(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
