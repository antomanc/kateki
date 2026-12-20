package dev.antomanc.kateki.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Clock
import java.time.Duration

/** No request text, argument values, response content, error messages or caller-controlled names. */
internal class Diagnostics(private val clock: Clock) {
    private val entries = ArrayDeque<Pair<Long, JsonObject>>()

    @Synchronized
    fun record(tool: String, elapsedMs: Long, result: ToolCallResult) {
        val data = result.payload as? JsonObject ?: return
        trim()
        if (entries.size >= MAX_ENTRIES) entries.removeFirst()
        entries.addLast(
            clock.millis() to
                buildJsonObject {
                    put("tool", tool)
                    put("durationMs", elapsedMs)
                    put("responseBytes", data.toString().encodeToByteArray().size)
                    put("retry", data["deduplicated"] == JsonPrimitive(true))
                    if (result.isError) put("code", data["code"] ?: JsonPrimitive("ERROR"))
                    data["commandId"]?.let { put("commandId", it) }
                },
        )
    }

    @Synchronized
    fun recent(): JsonArray {
        trim()
        return JsonArray(entries.map { it.second })
    }

    private fun trim() {
        val cutoff = clock.millis() - Duration.ofHours(1).toMillis()
        while (entries.isNotEmpty() && entries.first().first < cutoff) entries.removeFirst()
    }

    private companion object {
        const val MAX_ENTRIES = 100
    }
}
