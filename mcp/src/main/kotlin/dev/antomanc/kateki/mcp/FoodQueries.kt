package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.errorResult
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

internal class FoodQueries(private val store: StateStore, private val resolver: FoodResolver) {
    suspend fun execute(args: JsonObject): ToolCallResult {
        val queries = parseQueries(args) ?: return errorResult("Provide query or queries (1..$MAX_BATCH nonblank strings).")
        val batch = "queries" in args
        val state = WeightState.entries.find { it.name == args.str("weight_state") }
        val limit = (args.int("limit") ?: if (batch) BATCH_LIMIT else SINGLE_LIMIT).coerceIn(1, MAX_LIMIT)
        val snapshot = store.currentSnapshot()
        val saved = snapshot?.let { store.savedFoods(it.syncEpoch) }.orEmpty()
        val local = resolver.search(queries.distinct(), snapshot, saved, state, limit)
        val weak = local.filterValues { hits -> hits.none { it.confidence == "high" } }
        val fallback = if (args.bool("off_fallback") == true) fallback(weak.keys.take(MAX_REMOTE), snapshot) else emptyMap()
        val results =
            queries.map { query ->
                val hits = (fallback[query].orEmpty() + local.getValue(query)).sortedBy { it.confidence == "low" }.take(limit)
                buildJsonObject {
                    put("query", query)
                    put("confidence", hits.firstOrNull()?.confidence ?: "none")
                    if (query in fallback) put("offAttempted", true)
                    if (hits.none { it.confidence == "high" }) put("hint", "No close name match. Try a barcode or a simpler food name.")
                    put("results", SyncJson.encodeToJsonElement(hits))
                }
            }
        return ToolCallResult(
            buildJsonObject {
                put("dietProfile", (snapshot?.settings?.dietProfile ?: DietaryProfile.OMNIVORE).name)
                if (batch) put("queries", JsonArray(results)) else results.single().forEach { (key, value) -> put(key, value) }
            },
        )
    }

    private fun parseQueries(args: JsonObject): List<String>? {
        if (("query" in args) == ("queries" in args)) return null
        val raw = if ("query" in args) listOf(args.getValue("query")) else args["queries"] as? JsonArray ?: return null
        if (raw.size !in 1..MAX_BATCH) return null
        return raw.map {
            (it as? JsonPrimitive)
                ?.takeIf { value -> value.isString }
                ?.content
                ?.trim()
                ?.takeIf { value -> value.length in 1..MAX_QUERY_LENGTH } ?: return null
        }
    }

    private suspend fun fallback(queries: List<String>, snapshot: SyncSnapshotV1?) =
        coroutineScope {
            queries
                .associateWith { query ->
                    async {
                        val barcode = query.takeIf { it.all(Char::isDigit) }
                        val hits = withTimeoutOrNull(REMOTE_TIMEOUT_MS) { resolver.lookupOff(barcode, query, snapshot) }.orEmpty()
                        hits.map { if (barcode == null) it.scored(searchTokens(query)) else it.copy(confidence = "high") }
                    }
                }.mapValues { it.value.await() }
        }

    companion object {
        const val MAX_BATCH = 12
        private const val MAX_QUERY_LENGTH = 160
        private const val SINGLE_LIMIT = 8
        private const val BATCH_LIMIT = 3
        private const val MAX_LIMIT = 20
        private const val MAX_REMOTE = 3
        private const val REMOTE_TIMEOUT_MS = 2500L
    }
}
