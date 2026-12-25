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
)

/**
 * MCP Streamable HTTP JSON-RPC 2.0 protocol handler (`2025-03-26` / `2025-11-25`).
 * Supports `initialize`, `notifications/initialized`, `ping`, `tools/list`, and `tools/call`.
 */
class McpProtocolHandler(
    private val executor: McpToolExecutor,
) {
    suspend fun handle(
        rawBody: String,
        readOnly: Boolean,
        incomingSessionId: String?,
    ): McpRpcResponse {
        val request =
            runCatching { SyncJson.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                ?: return McpRpcResponse(rpcError(JsonNull, CODE_PARSE_ERROR, "Invalid JSON-RPC payload."), HTTP_BAD_REQUEST)
        val id = request["id"]
        val method =
            request["method"]?.jsonPrimitive?.takeIf { it.isString }?.content
                ?: return McpRpcResponse(rpcError(id ?: JsonNull, CODE_INVALID_REQUEST, "Missing JSON-RPC method."), HTTP_BAD_REQUEST)
        val params = (request["params"] as? JsonObject) ?: JsonObject(emptyMap())
        if (method.startsWith("notifications/")) {
            return McpRpcResponse(body = null, statusCode = HTTP_ACCEPTED, sessionId = incomingSessionId)
        }
        val responseId = id ?: JsonNull
        return when (method) {
            "initialize" -> {
                handleInitialize(responseId, params)
            }

            "ping" -> {
                McpRpcResponse(rpcResult(responseId, buildJsonObject {}), sessionId = incomingSessionId)
            }

            "tools/list" -> {
                handleToolsList(responseId, readOnly, incomingSessionId)
            }

            "tools/call" -> {
                handleToolsCall(responseId, params, readOnly, incomingSessionId)
            }

            else -> {
                McpRpcResponse(
                    rpcError(responseId, CODE_METHOD_NOT_FOUND, "Unsupported method: $method"),
                    sessionId = incomingSessionId,
                )
            }
        }
    }

    private fun handleInitialize(
        id: JsonElement,
        params: JsonObject,
    ): McpRpcResponse {
        val requestedVersion = params["protocolVersion"]?.jsonPrimitive?.takeIf { it.isString }?.content
        val version = if (requestedVersion in SUPPORTED_VERSIONS) requestedVersion!! else LATEST_PROTOCOL_VERSION
        val sessionId = UUID.randomUUID().toString()
        val result =
            buildJsonObject {
                put("protocolVersion", version)
                putJsonObject("capabilities") {
                    putJsonObject("tools") {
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
        return McpRpcResponse(rpcResult(id, result), sessionId = sessionId)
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
