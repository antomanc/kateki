package dev.antomanc.kateki.core.ai.llm

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A fake provider endpoint: records each request and answers with the next canned body. */
class MockProvider(
    vararg responses: String,
    private val status: HttpStatusCode = HttpStatusCode.OK,
) {
    private val queue = ArrayDeque(responses.toList())
    val requests = mutableListOf<HttpRequestData>()

    val http =
        llmHttpClient(
            MockEngine { request ->
                requests += request
                respond(queue.removeFirst(), status, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )

    fun body(index: Int = requests.lastIndex): JsonObject =
        Json.parseToJsonElement((requests[index].body as TextContent).text).jsonObject
}

val mealSchema =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { putJsonObject("title") { put("type", "string") } }
        putJsonArray("required") { add(kotlinx.serialization.json.JsonPrimitive("title")) }
        put("additionalProperties", false)
    }

val searchTool =
    ToolSpec(
        name = "search_nutrition_db",
        description = "Look up foods",
        parameters =
            buildJsonObject {
                put("type", "object")
                putJsonObject("properties") {
                    putJsonObject("queries") {
                        put("type", "array")
                        putJsonObject("items") { put("type", "string") }
                    }
                }
                putJsonArray("required") { add(kotlinx.serialization.json.JsonPrimitive("queries")) }
                put("additionalProperties", false)
            },
    )
