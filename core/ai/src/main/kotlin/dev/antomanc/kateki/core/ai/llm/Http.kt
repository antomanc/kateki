package dev.antomanc.kateki.core.ai.llm

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import kotlinx.coroutines.delay
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Every provider call ends within these bounds; a timeout becomes the meal's ERROR state. */
object LlmTimeouts {
    const val CONNECT_MS = 10_000L
    const val REQUEST_MS = 240_000L
}

/**
 * The shared client for provider calls: bounded timeouts, and status codes handled here. The
 * socket timeout matches the request's: reasoning models send nothing while they think, and an
 * engine's own default (OkHttp's is 10 s) would cut them off first.
 */
fun llmHttpClient(engine: HttpClientEngine): HttpClient =
    HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = LlmTimeouts.CONNECT_MS
            requestTimeoutMillis = LlmTimeouts.REQUEST_MS
            socketTimeoutMillis = LlmTimeouts.REQUEST_MS
        }
    }

internal val WireJson = Json { ignoreUnknownKeys = true }

internal suspend fun HttpClient.postJson(
    url: String,
    body: JsonObject,
    headers: Map<String, String>,
): JsonObject =
    call {
        post(url) {
            headers.forEach { (name, value) -> header(name, value) }
            setBody(TextContent(body.toString(), ContentType.Application.Json))
        }
    }

internal suspend fun HttpClient.getJson(
    url: String,
    headers: Map<String, String>,
): JsonObject = call { get(url) { headers.forEach { (name, value) -> header(name, value) } } }

/** Model lists can contain malformed entries. Keep usable ids, never report an error page as a valid catalogue. */
internal fun JsonObject.modelIds(listKey: String, idKey: String, prefix: String = ""): List<String> {
    val entries = this[listKey] as? JsonArray ?: throw LlmException(LlmException.Kind.MALFORMED, "Missing model list")
    val ids =
        entries
            .mapNotNull { entry ->
                val id = (entry as? JsonObject)?.get(idKey) as? JsonPrimitive
                id
                    ?.takeIf { it.isString }
                    ?.content
                    ?.trim()
                    ?.removePrefix(prefix)
                    ?.takeIf { it.isNotBlank() }
            }.distinct()
    if (entries.isNotEmpty() && ids.isEmpty()) throw LlmException(LlmException.Kind.MALFORMED, "Invalid model list")
    return ids
}

/** A successful HTTP status can still carry fields of the wrong JSON type. */
internal inline fun JsonObject.readTurn(parse: (JsonObject) -> LlmTurn): LlmTurn =
    try {
        parse(this)
    } catch (e: IllegalArgumentException) {
        throw LlmException(LlmException.Kind.MALFORMED, "Unexpected provider response", e)
    }

private suspend fun call(request: suspend () -> HttpResponse): JsonObject {
    var response = send(request)
    retryDelay(response.status.value, response.headers[HttpHeaders.RetryAfter])?.let { wait ->
        delay(wait)
        response = send(request)
    }
    val text = response.bodyAsText()
    val status = response.status.value
    if (status !in HttpOk) throw LlmException(kindOf(status), "HTTP $status: ${errorMessage(text)}")
    return decode(text)
}

/** Retry once. A quota error without an explicit short delay needs the user's attention. */
private fun retryDelay(status: Int, retryAfter: String?): Long? {
    if (status !in HttpTransient && status != HTTP_TOO_MANY_REQUESTS) return null
    if (retryAfter == null) return TRANSIENT_RETRY_MS.takeIf { status in HttpTransient }
    val seconds = retryAfter.trim().toLongOrNull() ?: return null
    return seconds.takeIf { it in 0..MAX_RETRY_SECONDS }?.times(MILLIS_PER_SECOND)
}

/**
 * A provider that was reached but answers too slowly is a [LlmException.Kind.TIMEOUT]: retrying
 * when the network comes back would pay for the same slow call again. A connection that cannot
 * be opened, its connect timeout included (`ConnectTimeoutException` is an [IOException]), is
 * [LlmException.Kind.NETWORK], which the offline queue retries.
 */
private suspend fun send(request: suspend () -> HttpResponse): HttpResponse =
    try {
        request()
    } catch (e: HttpRequestTimeoutException) {
        throw LlmException(LlmException.Kind.TIMEOUT, "The provider did not answer in time", e)
    } catch (e: SocketTimeoutException) {
        throw LlmException(LlmException.Kind.TIMEOUT, "The provider did not answer in time", e)
    } catch (e: IOException) {
        throw LlmException(LlmException.Kind.NETWORK, "Network error", e)
    }

private fun decode(text: String): JsonObject =
    try {
        WireJson.parseToJsonElement(text).jsonObject
    } catch (e: SerializationException) {
        throw LlmException(LlmException.Kind.MALFORMED, "The provider returned invalid JSON", e)
    } catch (e: IllegalArgumentException) {
        throw LlmException(LlmException.Kind.MALFORMED, "The provider returned an unexpected body", e)
    }

private fun kindOf(status: Int): LlmException.Kind =
    when (status) {
        HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> LlmException.Kind.AUTH
        HTTP_TOO_MANY_REQUESTS -> LlmException.Kind.RATE_LIMIT
        in HttpServerError -> LlmException.Kind.SERVER
        else -> LlmException.Kind.BAD_REQUEST
    }

/** The provider's own error message (all three use `error.message`), cut short. */
private fun errorMessage(body: String): String {
    val message =
        runCatching {
            WireJson
                .parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonObject
                ?.get("message")
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()
    return (message ?: body).take(MAX_ERROR_CHARS)
}

private val HttpOk = 200..299
private val HttpTransient = setOf(502, 503, 504)
private val HttpServerError = 500..599
private const val MAX_RETRY_SECONDS = 5L
private const val MILLIS_PER_SECOND = 1_000L
private const val TRANSIENT_RETRY_MS = 1_500L
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val MAX_ERROR_CHARS = 300
