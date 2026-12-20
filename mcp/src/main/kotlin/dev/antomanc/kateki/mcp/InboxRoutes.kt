package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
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
