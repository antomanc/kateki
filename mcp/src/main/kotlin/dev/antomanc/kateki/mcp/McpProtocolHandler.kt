package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.sync.SyncJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

/** Outcome of handling one MCP Streamable HTTP JSON-RPC 2.0 request. */
data class McpRpcResponse(
    val body: JsonObject?,
    val statusCode: Int = 200,
    val sessionId: String? = null,
    val protocolVersion: String = McpProtocolHandler.LATEST_PROTOCOL_VERSION,
)

/**
 * MCP Streamable HTTP JSON-RPC 2.0 protocol handler (`2025-03-26` / `2025-11-25`).
 * Supports `initialize`, `notifications/initialized`, `ping`, `tools`, `resources`, and `prompts`.
 */
class McpProtocolHandler(
    private val executor: McpToolExecutor,
) {
    private val sessionVersions = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun handle(
        rawBody: String,
        readOnly: Boolean,
        incomingSessionId: String?,
    ): McpRpcResponse {
        val sessionVersion = incomingSessionId?.let { sessionVersions[it] } ?: LATEST_PROTOCOL_VERSION
        val request =
            runCatching { SyncJson.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                ?: return McpRpcResponse(
                    rpcError(JsonNull, CODE_PARSE_ERROR, "Invalid JSON-RPC payload."),
                    HTTP_BAD_REQUEST,
                    protocolVersion = sessionVersion,
                )
        val id = request["id"]
        val method =
            request.stringParam("method")
                ?: return McpRpcResponse(
                    rpcError(id ?: JsonNull, CODE_INVALID_REQUEST, "Missing JSON-RPC method."),
                    HTTP_BAD_REQUEST,
                    protocolVersion = sessionVersion,
                )
        val params = (request["params"] as? JsonObject) ?: JsonObject(emptyMap())
        if (method.startsWith("notifications/")) {
            return McpRpcResponse(
                body = null,
                statusCode = HTTP_ACCEPTED,
                sessionId = incomingSessionId,
                protocolVersion = sessionVersion,
            )
        }
        val responseId = id ?: JsonNull
        val response = dispatch(method, responseId, params, readOnly, incomingSessionId)
        return if (method == "initialize") response else response.copy(protocolVersion = sessionVersion)
    }

    private suspend fun dispatch(
        method: String,
        id: JsonElement,
        params: JsonObject,
        readOnly: Boolean,
        sessionId: String?,
    ): McpRpcResponse =
        when (method) {
            "initialize" -> handleInitialize(id, params)
            "ping" -> McpRpcResponse(rpcResult(id, buildJsonObject {}), sessionId = sessionId)
            "tools/list" -> handleToolsList(id, readOnly, sessionId)
            "tools/call" -> handleToolsCall(id, params, readOnly, sessionId)
            "resources/list" -> McpRpcResponse(rpcResult(id, resourcesListPayload()), sessionId = sessionId)
            "resources/read" -> handleResourcesRead(id, params, readOnly, sessionId)
            "prompts/list" -> McpRpcResponse(rpcResult(id, promptsListPayload()), sessionId = sessionId)
            "prompts/get" -> handlePromptsGet(id, params, sessionId)
            else -> McpRpcResponse(rpcError(id, CODE_METHOD_NOT_FOUND, "Unsupported method: $method"), sessionId = sessionId)
        }

    private fun handleInitialize(
        id: JsonElement,
        params: JsonObject,
    ): McpRpcResponse {
        val requestedVersion = params.stringParam("protocolVersion")
        val version = if (requestedVersion in SUPPORTED_VERSIONS) requestedVersion!! else LATEST_PROTOCOL_VERSION
        val sessionId = UUID.randomUUID().toString()
        sessionVersions[sessionId] = version
        val result =
            buildJsonObject {
                put("protocolVersion", version)
                putJsonObject("capabilities") {
                    putJsonObject("tools") {
                        put("listChanged", false)
                    }
                    putJsonObject("resources") {
                        put("listChanged", false)
                    }
                    putJsonObject("prompts") {
                        put("listChanged", false)
                    }
                }
                putJsonObject("serverInfo") {
                    put("name", SERVER_NAME)
                    put("version", SERVER_VERSION)
                }
                put(
                    "instructions",
                    "Start with get_context. Grounding: search_foods for whole foods/pantry; lookup_off (barcode first) " +
                        "for packaged foods; source.type='label' for package transcriptions (deduplicated by barcode). " +
                        "Tool routing: fit_portions = preview dosing for a new meal; adjust_meal = edit/fit 1 existing meal; " +
                        "optimize_day = jointly fit multiple meals; solve_alternatives = compare meal/ingredient options; " +
                        "queue_meal = log new meal; add_meal_items = append only; edit_meal = title/time/remove/reorder/batch; " +
                        "delete_or_replace_meal = delete or full replacement. " +
                        "Use fresh get_day fingerprints, reuse idempotency_key on retry, check get_sync_status for confirmation. " +
                        "Missing nutrients are unknown; never invent micronutrients or do macro arithmetic.",
                )
            }
        return McpRpcResponse(rpcResult(id, result), sessionId = sessionId, protocolVersion = version)
    }

    private suspend fun handleResourcesRead(
        id: JsonElement,
        params: JsonObject,
        readOnly: Boolean,
        sessionId: String?,
    ): McpRpcResponse {
        val uri =
            params.stringParam("uri")
                ?: return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, "Missing resource uri."), sessionId = sessionId)
        val toolResult =
            when (uri) {
                "kateki://context" -> executor.execute("get_context", JsonObject(emptyMap()), readOnly)
                "kateki://day/today" -> executor.execute("get_day", JsonObject(emptyMap()), readOnly)
                "kateki://pantry" -> executor.execute("get_pantry_and_presets", JsonObject(emptyMap()), readOnly)
                else -> return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, "Unknown resource uri: $uri"), sessionId = sessionId)
            }
        if (toolResult.isError) {
            val message = (toolResult.payload as? JsonObject)?.stringParam("error") ?: "Resource unavailable: $uri"
            return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, message), sessionId = sessionId)
        }
        val serialized = SyncJson.encodeToString(JsonElement.serializer(), toolResult.payload)
        val result =
            buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("uri", uri)
                                put("mimeType", "application/json")
                                put("text", serialized)
                            },
                        )
                    },
                )
            }
        return McpRpcResponse(rpcResult(id, result), sessionId = sessionId)
    }

    private fun handlePromptsGet(
        id: JsonElement,
        params: JsonObject,
        sessionId: String?,
    ): McpRpcResponse {
        val name =
            params.stringParam("name")
                ?: return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, "Missing prompt name."), sessionId = sessionId)
        val payload =
            promptPayload(name)
                ?: return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, "Unknown prompt: $name"), sessionId = sessionId)
        return McpRpcResponse(rpcResult(id, payload), sessionId = sessionId)
    }

    private fun handleToolsList(
        id: JsonElement,
        readOnly: Boolean,
        sessionId: String?,
    ): McpRpcResponse {
        val result = buildJsonObject { put("tools", McpToolSchemas.allTools(readOnly)) }
        return McpRpcResponse(rpcResult(id, result), sessionId = sessionId)
    }

    private suspend fun handleToolsCall(
        id: JsonElement,
        params: JsonObject,
        readOnly: Boolean,
        sessionId: String?,
    ): McpRpcResponse {
        val name =
            params["name"]?.jsonPrimitive?.takeIf { it.isString }?.content
                ?: return McpRpcResponse(rpcError(id, CODE_INVALID_PARAMS, "Missing tool name."), sessionId = sessionId)
        val args = (params["arguments"] as? JsonObject) ?: JsonObject(emptyMap())
        val toolResult = executor.execute(name, args, readOnly)
        val serialized = SyncJson.encodeToString(JsonElement.serializer(), toolResult.payload)
        val result =
            buildJsonObject {
                put(
                    "content",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("type", "text")
                                put("text", serialized)
                            },
                        )
                    },
                )
                put("structuredContent", toolResult.payload)
                put("isError", toolResult.isError)
            }
        return McpRpcResponse(rpcResult(id, result), sessionId = sessionId)
    }

    private fun rpcResult(
        id: JsonElement,
        result: JsonObject,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }

    private fun rpcError(
        id: JsonElement,
        code: Int,
        message: String,
    ): JsonObject =
        buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            putJsonObject("error") {
                put("code", code)
                put("message", message)
            }
        }

    companion object {
        const val LATEST_PROTOCOL_VERSION = "2025-11-25"
        private val SUPPORTED_VERSIONS = setOf("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")
        private const val SERVER_NAME = "kateki-mcp"
        private const val SERVER_VERSION = "0.2.0"
        private const val HTTP_ACCEPTED = 202
        private const val HTTP_BAD_REQUEST = 400
        private const val CODE_PARSE_ERROR = -32700
        private const val CODE_INVALID_REQUEST = -32600
        private const val CODE_METHOD_NOT_FOUND = -32601
        private const val CODE_INVALID_PARAMS = -32602
    }
}

private fun JsonObject.stringParam(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun resourcesListPayload(): JsonObject =
    buildJsonObject {
        put(
            "resources",
            buildJsonArray {
                add(
                    resourceDef(
                        uri = "kateki://context",
                        name = "Nutrition Context",
                        description = "Current local time, targets, phase, preferences, and phone capabilities.",
                    ),
                )
                add(
                    resourceDef(
                        uri = "kateki://day/today",
                        name = "Today's Diary",
                        description = "Today's targets, logged and planned meals, and remaining calories/macros.",
                    ),
                )
                add(
                    resourceDef(
                        uri = "kateki://pantry",
                        name = "Pantry & Presets",
                        description = "Saved usuals, custom foods, pantry inventory, and aliases.",
                    ),
                )
            },
        )
    }

private fun promptsListPayload(): JsonObject =
    buildJsonObject {
        put(
            "prompts",
            buildJsonArray {
                add(promptDef("daily-checkin", "Review today's intake, remaining macros, and weight trend."))
                add(promptDef("plan-remaining-macros", "Plan remaining meals for today to hit calorie and protein targets."))
                add(promptDef("weekly-review", "Summarize the last 7 days of intake, adaptive TDEE, and adherence."))
            },
        )
    }

private fun promptPayload(name: String): JsonObject? {
    val instruction =
        when (name) {
            "daily-checkin" -> {
                "Call get_context(include_coach=true) and get_day(summary_only=true). Summarize eaten vs planned calories " +
                    "and macros, remaining budget for today, active phase/guardrails, and EWMA weight trend."
            }

            "plan-remaining-macros" -> {
                "Call get_context, get_day, and get_pantry_and_presets. Propose concrete meals using grounded foods " +
                    "(search_foods + fit_portions) to hit today's remaining calories and protein, showing exact gram amounts before logging."
            }

            "weekly-review" -> {
                "Call get_context(include_coach=true) and get_report(days=7, compare=true). Summarize 7-day average intake, " +
                    "protein/fiber adherence, adaptive TDEE trend, and practical adjustments for next week."
            }

            else -> {
                return null
            }
        }
    return buildJsonObject {
        put("description", name)
        put(
            "messages",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("role", "user")
                        putJsonObject("content") {
                            put("type", "text")
                            put("text", instruction)
                        }
                    },
                )
            },
        )
    }
}

private fun resourceDef(uri: String, name: String, description: String): JsonObject =
    buildJsonObject {
        put("uri", uri)
        put("name", name)
        put("description", description)
        put("mimeType", "application/json")
    }

private fun promptDef(name: String, description: String): JsonObject =
    buildJsonObject {
        put("name", name)
        put("description", description)
    }
