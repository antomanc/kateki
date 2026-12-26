package dev.antomanc.kateki.core.data.sync

import dev.antomanc.kateki.core.sync.SyncInboxResponse
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotAckResponse
import dev.antomanc.kateki.core.sync.SyncSnapshotUpload
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

/** Low-level transport error returned when talking to the self-hosted Kateki MCP sync endpoint. */
class SyncTransportException(
    val statusCode: Int?,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Network boundary for Kateki's Snapshot + Inbox sync protocol. */
interface RemoteSyncTransport {
    suspend fun undo(baseUrl: String, token: String, id: String): Boolean = false

    suspend fun awaitChanges(baseUrl: String, token: String): Boolean? = null

    /** Returns pending commands, or null when the server has no snapshot yet (404). */
    suspend fun fetchInbox(
        baseUrl: String,
        token: String,
    ): SyncInboxResponse?

    /** Atomically uploads the latest snapshot together with any un-acked receipts. */
    suspend fun uploadSnapshot(
        baseUrl: String,
        token: String,
        upload: SyncSnapshotUpload,
    ): SyncSnapshotAckResponse
}

class KtorRemoteSyncTransport(
    private val http: HttpClient,
) : RemoteSyncTransport {
    private val plainFallbackUrls =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<String>()

    override suspend fun undo(baseUrl: String, token: String, id: String): Boolean =
        runRequest {
            val clean = baseUrl.trim().trimEnd('/')
            http
                .post("$clean/sync/undo") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    setBody(id)
                }.status == HttpStatusCode.NoContent
        }

    override suspend fun awaitChanges(baseUrl: String, token: String): Boolean? =
        runRequest {
            val clean = baseUrl.trim().trimEnd('/')
            val response = http.get("$clean/sync/signal") { header(HttpHeaders.Authorization, "Bearer $token") }
            when (response.status) {
                HttpStatusCode.NotFound -> {
                    null
                }

                HttpStatusCode.OK -> {
                    when (response.bodyAsText()) {
                        "pending" -> true
                        "idle" -> false
                        else -> null
                    }
                }

                else -> {
                    throw SyncTransportException(response.status.value, "Cannot read change signal")
                }
            }
        }

    override suspend fun fetchInbox(
        baseUrl: String,
        token: String,
    ): SyncInboxResponse? =
        runRequest {
            val clean = baseUrl.trim().trimEnd('/')
            val response =
                http.get("$clean/sync/inbox") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
            if (response.status == HttpStatusCode.NotFound) return@runRequest null
            if (!response.status.isSuccess()) {
                throw SyncTransportException(response.status.value, "HTTP ${response.status.value} reading inbox")
            }
            SyncJson.decodeFromString(SyncInboxResponse.serializer(), response.bodyAsText())
        }

    override suspend fun uploadSnapshot(
        baseUrl: String,
        token: String,
        upload: SyncSnapshotUpload,
    ): SyncSnapshotAckResponse =
        runRequest {
            val clean = baseUrl.trim().trimEnd('/')
            val rawJson = SyncJson.encodeToString(SyncSnapshotUpload.serializer(), upload)
            val useGzip = clean !in plainFallbackUrls
            var response =
                if (useGzip) {
                    val compressed =
                        java.io.ByteArrayOutputStream().use { out ->
                            java.util.zip
                                .GZIPOutputStream(out)
                                .use { gz -> gz.write(rawJson.toByteArray(Charsets.UTF_8)) }
                            out.toByteArray()
                        }
                    http.put("$clean/sync/snapshot") {
                        header(HttpHeaders.Authorization, "Bearer $token")
                        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        header(HttpHeaders.ContentEncoding, "gzip")
                        setBody(compressed)
                    }
                } else {
                    putPlainSnapshot(clean, token, rawJson)
                }
            if (useGzip && (response.status == HttpStatusCode.BadRequest || response.status == HttpStatusCode.UnsupportedMediaType)) {
                plainFallbackUrls += clean
                response = putPlainSnapshot(clean, token, rawJson)
            }
            if (!response.status.isSuccess()) {
                throw SyncTransportException(response.status.value, "HTTP ${response.status.value} uploading snapshot")
            }
            SyncJson.decodeFromString(SyncSnapshotAckResponse.serializer(), response.bodyAsText())
        }

    private suspend fun putPlainSnapshot(
        cleanBaseUrl: String,
        token: String,
        rawJson: String,
    ) = http.put("$cleanBaseUrl/sync/snapshot") {
        header(HttpHeaders.Authorization, "Bearer $token")
        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        setBody(rawJson)
    }

    private suspend fun <T> runRequest(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SyncTransportException) {
            throw e
        } catch (e: HttpRequestTimeoutException) {
            throw SyncTransportException(null, "Request timed out", e)
        } catch (e: IOException) {
            throw SyncTransportException(null, "Server unreachable", e)
        } catch (e: SerializationException) {
            throw SyncTransportException(null, "Invalid server response", e)
        }
}
