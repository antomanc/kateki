package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.CountedFood
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.LocalFoodQuery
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
        val selectedNutrients = args.nutrientSelectionOrEmpty()
        val snapshot = store.currentOverlay()?.snapshot
        val saved = snapshot?.let { store.savedFoods(it.syncEpoch) }.orEmpty()
        val aliases =
            snapshot
                ?.records()
                .orEmpty()
                .filter { it.section == "alias" }
                .associateBy { it.name.lowercase() }
        val parsed = queries.associateWith { parseAlias(it, aliases) }
        val local = lookup(parsed, snapshot, saved, state, limit)
        val weak = local.filterValues { hits -> hits.none { it.confidence == "high" } }
        val fallback = if (args.bool("off_fallback") == true) fallback(weak.keys.take(MAX_REMOTE), snapshot, saved) else emptyMap()
        val results =
            queries.map { query ->
                formatQueryResult(
                    query = query,
                    localHits = local.getValue(query),
                    offHits = fallback[query],
                    dose = parsed[query],
                    limit = limit,
                    selectedNutrients = selectedNutrients,
                )
            }
        return ToolCallResult(
            buildJsonObject {
                put("dietProfile", (snapshot?.settings?.dietProfile ?: DietaryProfile.OMNIVORE).name)
                if (batch) put("queries", JsonArray(results)) else results.single().forEach { (key, value) -> put(key, value) }
            },
        )
    }

    private fun formatQueryResult(
        query: String,
        localHits: List<SearchFoodHit>,
        offHits: List<SearchFoodHit>?,
        dose: LocalFoodQuery?,
        limit: Int,
        selectedNutrients: List<dev.antomanc.kateki.core.model.Nutrient>,
    ): JsonObject {
        val hits =
            (offHits.orEmpty() + localHits)
                .distinctBy { it.ref }
                .sortedBy { it.confidence == "low" }
                .take(limit)
        return buildJsonObject {
            put("query", query)
            put("confidence", hits.firstOrNull()?.confidence ?: "none")
            if (offHits != null) {
                put("offAttempted", true)
                put("offResultCount", offHits.size)
            }
            if (hits.none { it.confidence == "high" }) {
                put(
                    "hint",
                    if (offHits != null && offHits.isEmpty()) {
                        "No exact local or Open Food Facts match. Try a shorter query, ask for the barcode, or use source.type='label'."
                    } else {
                        "No close name match. Try a barcode or a simpler food name."
                    },
                )
            }
            if (hits.count { it.confidence == "high" } > 1 || hits.isEmpty()) put("suggestedAction", "ask_user")
            put(
                "results",
                SyncJson.encodeToJsonElement(
                    hits.map {
                        it
                            .copy(requestedGrams = dose?.doseFor(it.ref.removePrefix("db:")))
                            .withNutrients(selectedNutrients)
                    },
                ),
            )
        }
    }

    private suspend fun lookup(
        parsed: Map<String, LocalFoodQuery?>,
        snapshot: SyncSnapshotV1?,
        saved: List<CustomFood>,
        state: WeightState?,
        limit: Int,
    ): Map<String, List<SearchFoodHit>> {
        val names = parsed.keys.associateWith { parsed[it]?.name ?: it }
        val matches = resolver.search(names.values.distinct(), snapshot, saved, state, limit)
        return names.mapValues { (query, name) ->
            val count = CountedFood.portion(query)
            val exact = count?.let { resolver.byId(it.first, snapshot?.settings?.dietProfile ?: DietaryProfile.OMNIVORE) }
            (listOfNotNull(exact) + matches.getValue(name)).distinctBy { it.ref }
        }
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

    private suspend fun fallback(queries: List<String>, snapshot: SyncSnapshotV1?, saved: List<CustomFood>) =
        coroutineScope {
            queries
                .associateWith { query ->
                    async {
                        val barcode = query.takeIf { it.all(Char::isDigit) }
                        val hits = withTimeoutOrNull(REMOTE_TIMEOUT_MS) { resolver.lookupOff(barcode, query, snapshot, saved) }.orEmpty()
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

private fun parseAlias(query: String, aliases: Map<String, dev.antomanc.kateki.core.sync.AgentRecord>): LocalFoodQuery? {
    val parsed = LocalFoodQuery.parse(query)
    val alias = aliases[(parsed?.name ?: query).lowercase()] ?: return parsed
    val resolved = LocalFoodQuery.parse(alias.value) ?: return parsed
    val grams = parsed?.takeIf { it.explicitGrams }?.grams ?: alias.grams ?: return resolved
    return resolved.copy(grams = grams, explicitGrams = true)
}
