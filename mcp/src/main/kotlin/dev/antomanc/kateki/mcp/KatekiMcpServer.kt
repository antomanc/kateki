package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotAckResponse
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import java.net.URI
import java.security.MessageDigest

/** Auth scope resolved for an incoming `/mcp` Bearer token. */
private enum class McpScope { READ_WRITE, READ_ONLY }

/**
 * Installs Kateki's MCP Streamable HTTP endpoint (`/mcp`), Android Snapshot + Inbox sync routes
 * (`/sync/snapshot`, `/sync/inbox`), and minimal health check (`/health`) onto a Ktor [Application].
 */
fun Application.configureKatekiMcp(
    config: McpConfig,
    store: StateStore,
    protocol: McpProtocolHandler,
) {
    routing {
        get("/health") {
            call.respondText(
                text = """{"ok":true,"simulationMode":${config.simulationMode}}""",
                contentType = ContentType.Application.Json,
            )
        }
        registerSyncRoutes(config, store)
        registerMcpRoutes(config, protocol)
    }
}

private fun Route.registerSyncRoutes(
    config: McpConfig,
    store: StateStore,
) {
    put("/sync/snapshot") {
        if (!call.hasSyncAuth(config.syncToken)) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized sync token.")
            return@put
        }
        val upload =
            try {
                SyncJson.decodeFromString(SyncSnapshotUpload.serializer(), call.receiveText())
            } catch (_: SerializationException) {
                call.respondJsonError(HttpStatusCode.BadRequest, "Malformed SyncSnapshotUpload JSON.")
                return@put
            } catch (_: IllegalArgumentException) {
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid SyncSnapshotUpload payload.")
                return@put
            }
        when (val outcome = store.applySnapshotUpload(upload)) {
            is SnapshotUploadOutcome.Accepted -> {
                call.respondText(
                    text = SyncJson.encodeToString(SyncSnapshotAckResponse.serializer(), outcome.response),
                    contentType = ContentType.Application.Json,
                )
            }

            is SnapshotUploadOutcome.StaleRevision -> {
                call.respondJsonError(
                    HttpStatusCode.Conflict,
                    "Stale snapshot revision ${outcome.providedRevision}; current is ${outcome.currentRevision}.",
                )
            }

            is SnapshotUploadOutcome.SimulationBlocked -> {
                call.respondJsonError(HttpStatusCode.Conflict, outcome.message)
            }
        }
    }

    get("/sync/signal") {
        if (!call.hasSyncAuth(config.syncToken)) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized sync token.")
            return@get
        }
        call.respondText(if (store.awaitPending()) "pending" else "idle")
    }
    get("/sync/inbox") {
        if (!call.hasSyncAuth(config.syncToken)) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized sync token.")
            return@get
        }
        val payload = store.deliverPendingInbox()
        if (payload == null) {
            call.respondJsonError(HttpStatusCode.NotFound, "No snapshot registered yet.")
            return@get
        }
        call.respondText(
            text = SyncJson.encodeToString(SyncInboxResponse.serializer(), payload),
            contentType = ContentType.Application.Json,
        )
    }
}

private fun Route.registerMcpRoutes(
    config: McpConfig,
    protocol: McpProtocolHandler,
) {
    post("/mcp") {
        if (!call.hasAllowedOrigin(config.allowedOrigins)) {
            call.respondJsonError(HttpStatusCode.Forbidden, "Origin not allowed.")
            return@post
        }
        val scope = call.resolveMcpScope(config)
        if (scope == null) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized MCP token.")
            return@post
        }
        val sessionId = call.request.header(HEADER_SESSION_ID)
        val rpc = protocol.handle(call.receiveText(), readOnly = scope == McpScope.READ_ONLY, incomingSessionId = sessionId)
        rpc.sessionId?.let { call.response.header(HEADER_SESSION_ID, it) }
        call.response.header(HEADER_PROTOCOL_VERSION, McpProtocolHandler.LATEST_PROTOCOL_VERSION)
        if (rpc.body == null) {
            call.respond(HttpStatusCode.fromValue(rpc.statusCode))
        } else {
            call.respondText(
                text = SyncJson.encodeToString(JsonObject.serializer(), rpc.body),
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.fromValue(rpc.statusCode),
            )
        }
    }

    get("/mcp") {
        call.respondJsonError(HttpStatusCode.MethodNotAllowed, "Use POST /mcp for Streamable HTTP JSON-RPC requests.")
    }

    delete("/mcp") {
        if (call.resolveMcpScope(config) == null) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized MCP token.")
            return@delete
        }
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun ApplicationCall.bearerToken(): String? {
    val header = request.header(HttpHeaders.Authorization) ?: return null
    if (!header.startsWith("Bearer ", ignoreCase = true)) return null
    return header.substring(BEARER_PREFIX_LEN).trim().takeIf { it.isNotEmpty() }
}

private fun ApplicationCall.hasSyncAuth(expected: String?): Boolean {
    val provided = bearerToken() ?: return false
    return !expected.isNullOrBlank() && constantTimeEquals(provided, expected)
}

private fun ApplicationCall.resolveMcpScope(config: McpConfig): McpScope? {
    val provided = bearerToken() ?: return null
    return when {
        !config.mcpToken.isNullOrBlank() && constantTimeEquals(provided, config.mcpToken) -> McpScope.READ_WRITE
        !config.mcpReadOnlyToken.isNullOrBlank() && constantTimeEquals(provided, config.mcpReadOnlyToken) -> McpScope.READ_ONLY
        else -> null
    }
}

private fun ApplicationCall.hasAllowedOrigin(allowedOrigins: Set<String>): Boolean {
    val rawOrigin = request.header(HttpHeaders.Origin)?.trim()?.takeIf { it.isNotEmpty() } ?: return true
    val parsed = parseNormalizedOrigin(rawOrigin) ?: return false
    val allowed = allowedOrigins.mapNotNull(::parseNormalizedOrigin)
    if (parsed in allowed) return true
    return parsed.scheme in loopbackSchemes && parsed.host in loopbackHosts
}

private data class NormalizedOrigin(
    val scheme: String,
    val host: String,
    val port: Int,
)

private fun parseNormalizedOrigin(raw: String): NormalizedOrigin? {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val hasExtraParts = (uri.path.isNotEmpty() && uri.path != "/") || uri.query != null || uri.fragment != null
    if (uri.userInfo != null || hasExtraParts) return null
    val port = normalizedPort(uri.port, scheme) ?: return null
    return NormalizedOrigin(scheme, host, port)
}

private fun normalizedPort(
    port: Int,
    scheme: String,
): Int? =
    when {
        port in 1..MAX_PORT -> port
        port == -1 && scheme == "https" -> DEFAULT_HTTPS_PORT
        port == -1 && scheme == "http" -> DEFAULT_HTTP_PORT
        else -> null
    }

private suspend fun ApplicationCall.respondJsonError(
    status: HttpStatusCode,
    message: String,
) {
    val escaped = message.replace("\\", "\\\\").replace("\"", "\\\"")
    respondText(text = """{"error":"$escaped"}""", contentType = ContentType.Application.Json, status = status)
}

private fun constantTimeEquals(
    a: String,
    b: String,
): Boolean = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

private const val BEARER_PREFIX_LEN = 7
private const val DEFAULT_HTTP_PORT = 80
private const val DEFAULT_HTTPS_PORT = 443
private const val MAX_PORT = 65_535
private val loopbackSchemes = setOf("http", "https")
private val loopbackHosts = setOf("127.0.0.1", "localhost", "[::1]")
private const val HEADER_SESSION_ID = "Mcp-Session-Id"
private const val HEADER_PROTOCOL_VERSION = "MCP-Protocol-Version"
