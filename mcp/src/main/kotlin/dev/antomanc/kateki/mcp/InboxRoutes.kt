package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

internal fun Route.registerInboxRoutes(config: McpConfig, store: StateStore) {
    post("/sync/undo") {
        if (!call.hasSyncAuth(config.syncToken)) {
            call.respondJsonError(HttpStatusCode.Unauthorized, "Unauthorized sync token.")
            return@post
        }
        val id = call.receiveText()
        try {
            store.undo(
                kotlinx.serialization.json.buildJsonObject {
                    put("command_id", kotlinx.serialization.json.JsonPrimitive(id))
                    put("idempotency_key", kotlinx.serialization.json.JsonPrimitive("phone-undo:$id"))
                },
            )
            call.respond(HttpStatusCode.NoContent)
        } catch (_: WriteConflict) {
            call.respondJsonError(HttpStatusCode.Conflict, "Operation no longer reversible.")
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

internal class PayloadTooLargeException : Exception()

internal suspend fun readSnapshotBody(call: ApplicationCall): String {
    val isGzip = call.request.header(HttpHeaders.ContentEncoding).equals("gzip", ignoreCase = true)
    val bytes = call.receive<ByteArray>()
    val maxWire = if (isGzip) MAX_SNAPSHOT_COMPRESSED_BYTES else MAX_SNAPSHOT_BYTES
    if (bytes.size > maxWire) throw PayloadTooLargeException()
    if (!isGzip) return bytes.toString(Charsets.UTF_8)
    java.util.zip.GZIPInputStream(bytes.inputStream()).use { gz ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(GZIP_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = gz.read(buf)
            if (read <= 0) break
            total += read
            if (total > MAX_SNAPSHOT_BYTES) throw PayloadTooLargeException()
            out.write(buf, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}

private const val MAX_SNAPSHOT_COMPRESSED_BYTES = 10 * 1024 * 1024
private const val MAX_SNAPSHOT_BYTES = 32 * 1024 * 1024
private const val GZIP_BUFFER_BYTES = 8 * 1024
