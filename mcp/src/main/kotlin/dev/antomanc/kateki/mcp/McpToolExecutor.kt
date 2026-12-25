package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.CoachInput
import dev.antomanc.kateki.core.model.CoachSummary
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.fitPortions
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.OverlayDayView
import dev.antomanc.kateki.core.sync.OverlayMeal
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.toDomain
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Result returned by an MCP tool invocation. */
data class ToolCallResult(
    val payload: JsonElement,
    val isError: Boolean = false,
)

/** Executes Kateki MCP tools against [StateStore] and [FoodResolver]. */
class McpToolExecutor(
    private val store: StateStore,
    private val resolver: FoodResolver,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val diagnostics = if (System.getenv("KATEKI_MCP_DIAGNOSTICS") == "true") Diagnostics(clock) else null
    private val writer = McpWriteTools(store, resolver, clock)

    private val handlers: Map<String, suspend (JsonObject) -> ToolCallResult> =
        mapOf(
            "get_day" to ::handleGetDay,
            "get_report" to store::report,
            "solve_alternatives" to AgentPlanner(store, resolver)::solve,
            "plan_days" to AgentPlanner(store, resolver)::plan,
            "find_substitutions" to AgentPlanner(store, resolver)::substitute,
            "get_shopping_list" to store::shopping,
            "manage_memory" to store::manageMemory,
            "undo" to store::undo,
            "get_coach_context" to ::handleGetCoachContext,
            "get_pantry_and_presets" to ::handleGetPantryAndPresets,
            "search_foods" to FoodQueries(store, resolver)::execute,
            "lookup_off" to ::handleLookupOff,
            "fit_portions" to ::handleFitPortions,
            "get_sync_status" to ::handleGetSyncStatus,
            "optimize_day" to DayOptimizer(store, clock)::execute,
            "edit_meal" to MealEdits(store, writer, clock)::execute,
            "queue_meal" to writer::queueMeal,
            "add_meal_items" to { MealAdjustment(store, clock).append(it, writer) },
            "adjust_meal" to MealAdjustment(store, clock)::execute,
            "delete_or_replace_meal" to writer::deleteOrReplaceMeal,
            "set_day_kind" to writer::setDayKind,
            "queue_weight" to writer::queueWeight,
        )

    suspend fun execute(
        name: String,
        arguments: JsonObject,
        readOnly: Boolean,
    ): ToolCallResult {
        if (readOnly && name in McpToolSchemas.WRITE_TOOL_NAMES) {
            return errorResult("Write tool '$name' is not permitted with a read-only MCP token.")
        }
        val preview = arguments.bool("preview")
        if ("preview" in arguments && preview == null) return errorResult("preview must be boolean.")
        val started = System.nanoTime()
        val raw = dispatch(name, arguments, readOnly, preview)
        val result = raw.copy(payload = compactJsonFloats(raw.payload))
        if (name in handlers || name == "get_context") {
            diagnostics?.record(
                name,
                java.time.Duration
                    .ofNanos(System.nanoTime() - started)
                    .toMillis(),
                result,
            )
        }
        return result
    }

    private suspend fun dispatch(name: String, arguments: JsonObject, readOnly: Boolean, preview: Boolean?): ToolCallResult {
        return try {
            when {
                name == "get_sync_status" && arguments.bool("diagnostics") == true && !readOnly -> {
                    ToolCallResult(
                        buildJsonObject {
                            put("enabled", diagnostics != null)
                            put("recent", diagnostics?.recent() ?: JsonArray(emptyList()))
                        },
                    )
                }

                name == "get_context" -> {
                    store.context(arguments, clock, readOnly)
                }

                preview != true && name in setOf("edit_meal", "delete_or_replace_meal", "optimize_day") -> {
                    decorate(name, store.replay(name, arguments) ?: handlers.getValue(name)(arguments), false)
                }

                name !in handlers -> {
                    errorResult("Unknown tool: $name")
                }

                else -> {
                    decorate(name, handlers.getValue(name)(arguments), preview == true)
                }
            }
        } catch (e: WriteConflict) {
            errorResult(e.message.orEmpty(), e.code)
        }
    }

    private suspend fun decorate(name: String, result: ToolCallResult, preview: Boolean): ToolCallResult {
        if (result.isError || name !in McpToolSchemas.WRITE_TOOL_NAMES) return result
        val data = result.payload as JsonObject
        if (preview) {
            return ToolCallResult(
                buildJsonObject {
                    (data - listOf("commandId", "status", "deduplicated")).forEach { (k, v) -> put(k, v) }
                    put("preview", true)
                },
            )
        }
        val status = data.str("commandId")?.let { store.commandStatus(it) }
        return ToolCallResult(
            buildJsonObject {
                data.forEach { (k, v) -> put(k, v) }
                if (status != null && data.str("status") != "APPLIED_IN_INBOX") put("status", status.status)
            },
        )
    }

    private suspend fun handleGetDay(args: JsonObject): ToolCallResult {
        val overlay = store.currentOverlay() ?: return noSnapshotError()
        val now = LocalDateTime.now(clock.withZone(overlay.zoneId))
        val today = now.toLocalDate()
        val date =
            args.str("date")?.let { raw ->
                runCatching { LocalDate.parse(raw) }.getOrNull() ?: return errorResult("Invalid ISO date: $raw")
            } ?: today
        val view = overlay.dayView(date, today)
        val summaryOnly = args.bool("summary_only") == true
        val includeMeals = args.bool("include_meals") ?: true
        val keys = if (summaryOnly) emptyList() else view.meals.flatMap { it.meal.items }.map { it.foodKey }
        return ToolCallResult(
            McpJsonFormatters.dayView(
                view,
                overlay.snapshot,
                store.simulationMode,
                now,
                summaryOnly,
                store.customFoods(overlay.snapshot.syncEpoch, keys),
                args.nutrientSelection(),
                includeMeals = includeMeals,
            ),
        )
    }

    private suspend fun handleGetCoachContext(args: JsonObject): ToolCallResult {
        val overlay = store.currentOverlay() ?: return noSnapshotError()
        val now = LocalDateTime.now(clock.withZone(overlay.zoneId))
        val today = now.toLocalDate()
        val days = (args.int("days") ?: DEFAULT_COACH_DAYS).coerceIn(1, MAX_COACH_DAYS)
        val includeMarkdown = args.bool("include_markdown") ?: false
        val input = overlay.coachInput(today = today, daysWindow = days, throughTime = now.toLocalTime())
        return ToolCallResult(
            McpJsonFormatters.coachContext(
                input = input,
                today = today,
                capturedAt = overlay.snapshot.capturedAt,
                simulationMode = store.simulationMode,
                includeMarkdown = includeMarkdown,
            ),
        )
    }

    private suspend fun handleGetPantryAndPresets(args: JsonObject): ToolCallResult {
        val snapshot = store.currentOverlay()?.snapshot ?: return noSnapshotError()
        val selected = args.nutrientSelectionOrEmpty()
        val saved = store.savedFoods(snapshot.syncEpoch).map { it.hit().withNutrients(selected) }
        return ToolCallResult(McpJsonFormatters.pantryAndPresets(snapshot, store.simulationMode, saved, selected))
    }

    private suspend fun handleLookupOff(args: JsonObject): ToolCallResult {
        val barcode = args.str("barcode")
        val query = args.str("query")
        if (barcode.isNullOrBlank() && query.isNullOrBlank()) {
            return errorResult("Provide either 'barcode' or 'query'.")
        }
        val selected = args.nutrientSelectionOrEmpty()
        val snapshot = store.currentSnapshot()
        val saved = snapshot?.let { store.savedFoods(it.syncEpoch) }.orEmpty()
        val hits = resolver.lookupOff(barcode, query, snapshot, saved).map { it.withNutrients(selected) }
        return ToolCallResult(
            buildJsonObject {
                barcode?.let { put("barcode", it) }
                query?.let { put("query", it) }
                put("found", hits.isNotEmpty())
                if (hits.isEmpty()) {
                    put("suggestedAction", if (!barcode.isNullOrBlank()) "use_label" else "ask_barcode_or_label")
                    put(
                        "hint",
                        if (!barcode.isNullOrBlank()) {
                            "Barcode not found in pantry or Open Food Facts. Transcribe package label with source.type='label'."
                        } else {
                            "No Open Food Facts match. Try a shorter query, ask for the barcode, or transcribe the package label."
                        },
                    )
                }
                put("results", SyncJson.encodeToJsonElement(hits))
            },
        )
    }

    private suspend fun handleFitPortions(args: JsonObject): ToolCallResult {
        val rawItems = (args["items"] as? JsonArray).orEmpty()
        if (rawItems.isEmpty()) return errorResult("'items' must be a non-empty array.")
        val snapshot = store.currentSnapshot()
        val planned = mutableListOf<PlannedIngredient>()
        val refs = mutableListOf<String?>()
        for ((index, obj) in rawItems.withIndex()) {
            val input = (obj as? JsonObject)?.let { parseMealItemInput(it) } ?: return errorResult("Invalid item at index $index.")
            val resolved =
                when (val r = store.resolve(resolver, input, snapshot)) {
                    is SyncValidationResult.Invalid -> return errorResult(r.reason)
                    is SyncValidationResult.Valid -> r.value
                }
            planned += PlannedIngredient(item = resolved.toDomain(id = index.toLong() + 1L), pinned = obj.bool("pinned") ?: false)
            refs += input.ref
        }
        val target =
            MealPlanNumbers(
                kcal = args.int("target_kcal"),
                protein = args.int("target_protein"),
                carbs = args.int("target_carbs"),
                fat = args.int("target_fat"),
            )
        if (target.isEmpty) return errorResult("Provide at least one target (target_kcal/protein/carbs/fat).")
        val proposal = MealPlanProposal(title = "Fit", note = "", items = planned)
        val fitted = proposal.fitPortions(target)
        return ToolCallResult(McpJsonFormatters.fitResult(proposal, fitted, target, refs, args.nutrientSelection()))
    }

    private suspend fun handleGetSyncStatus(args: JsonObject): ToolCallResult {
        val snapshot = store.currentSnapshot()
        val pending = store.pendingCommands()
        val commandId = args.str("command_id")?.trim()?.takeIf { it.isNotEmpty() }
        val recentLimit = (args.int("recent_limit") ?: DEFAULT_SYNC_RECENT_LIMIT).coerceIn(0, MAX_SYNC_RECENT_LIMIT)
        val specific = commandId?.let { store.commandStatus(it) }
        val recent = if (commandId == null && recentLimit > 0) store.recentStatuses(recentLimit) else emptyList()
        return ToolCallResult(
            McpJsonFormatters.syncStatus(
                simulationMode = store.simulationMode,
                snapshot = snapshot,
                pendingCount = pending.size,
                commandId = commandId,
                specific = specific,
                recent = recent,
                includeRecent = commandId == null && recentLimit > 0,
            ),
        )
    }

    companion object {
        private const val DEFAULT_COACH_DAYS = 7
        private const val MAX_COACH_DAYS = 28
        private const val DEFAULT_SYNC_RECENT_LIMIT = 5
        private const val MAX_SYNC_RECENT_LIMIT = 20

        internal fun macroJson(n: RoundedNutrients): JsonObject = macroJson(n.kcal, n.protein, n.carbs, n.fat)

        internal fun macroJson(
            kcal: Int,
            protein: Int,
            carbs: Int,
            fat: Int,
        ): JsonObject =
            buildJsonObject {
                put("kcal", kcal)
                put("protein", protein)
                put("carbs", carbs)
                put("fat", fat)
            }

        internal fun errorResult(
            message: String,
            code: String =
                if (message.startsWith(
                        "CONFLICT",
                    )
                ) {
                    "CONFLICT"
                } else {
                    "INVALID_REQUEST"
                },
        ): ToolCallResult =
            ToolCallResult(
                buildJsonObject {
                    put("error", message)
                    put("code", code)
                    put(
                        "suggestedAction",
                        when (code) {
                            "CONFLICT" -> "get_day"
                            "IDEMPOTENCY_CONFLICT" -> "get_sync_status"
                            else -> "check_arguments"
                        },
                    )
                },
                isError = true,
            )

        internal fun noSnapshotError(): ToolCallResult =
            errorResult("No Kateki snapshot loaded yet. Pair your Kateki Android app or start the server with --backup=...")

        internal fun parseMealItemInput(obj: JsonObject): McpMealItemInput? {
            val grams = obj.dbl("grams") ?: return null
            val state = obj.str("weight_state")?.let { runCatching { WeightState.valueOf(it) }.getOrNull() }
            return McpMealItemInput(
                ref = obj.str("ref"),
                name = obj.str("name"),
                grams = grams,
                weightState = state,
                isAddedFat = obj.bool("is_added_fat") ?: false,
                kcalPer100g = obj.dbl("kcal_per_100g"),
                proteinPer100g = obj.dbl("protein_per_100g"),
                carbsPer100g = obj.dbl("carbs_per_100g"),
                fatPer100g = obj.dbl("fat_per_100g"),
            )
        }

        internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        internal fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

        internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

        internal fun todayFor(
            snapshot: SyncSnapshotV1,
            clock: Clock,
        ): LocalDate {
            val zone = runCatching { ZoneId.of(snapshot.zoneId) }.getOrDefault(ZoneId.systemDefault())
            return LocalDate.now(clock.withZone(zone))
        }
    }
}

internal object McpJsonFormatters {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun dayView(
        view: OverlayDayView,
        snapshot: SyncSnapshotV1,
        simulationMode: Boolean,
        now: LocalDateTime,
        summaryOnly: Boolean,
        foods: Map<String, CustomFood>,
        selected: List<Nutrient>,
        includeMeals: Boolean = true,
    ): JsonObject =
        buildJsonObject {
            put("date", view.date.toString())
            put("isFuturePreLog", view.isFuture)
            put("snapshotCapturedAt", snapshot.capturedAt)
            put("simulationMode", simulationMode)
            view.targets.kind?.let { put("dayKind", it.name) }
            val t = view.targets.targets
            put("targets", McpToolExecutor.macroJson(t.kcal, t.protein, t.carbs, t.fat))
            val (planned, eaten) = view.meals.partition { it.date.atTime(it.meal.time) > now }
            val soFar = NutritionCalculator.summary(eaten.map { it.meal }, t)
            put("asOf", now.withNano(0).toString())
            put("zoneId", snapshot.zoneId)
            put("eaten", McpToolExecutor.macroJson(soFar.consumed))
            put("planned", McpToolExecutor.macroJson(NutritionCalculator.consumed(planned.map { it.meal })))
            val pending = view.meals.filter { it.pendingSync }.map { it.meal }
            put("pendingSync", McpToolExecutor.macroJson(NutritionCalculator.consumed(pending)))
            put("timingSource", "clock")
            if (selected.isNotEmpty()) {
                putJsonObject("nutrients") {
                    put("eaten", nutrientDetails(eaten.flatMap { it.meal.items }, selected))
                    put("planned", nutrientDetails(planned.flatMap { it.meal.items }, selected))
                    put("pendingSync", nutrientDetails(pending.flatMap { it.items }, selected))
                    put("total", nutrientDetails(view.meals.flatMap { it.meal.items }, selected))
                }
            }
            if (!summaryOnly) {
                putJsonArray("hours") {
                    view.meals.withIndex().groupBy { it.value.meal.time.hour }.forEach { (hour, entries) ->
                        add(
                            buildJsonObject {
                                put("hour", hour)
                                put("totals", McpToolExecutor.macroJson(NutritionCalculator.consumed(entries.map { it.value.meal })))
                                put("mealIndices", SyncJson.encodeToJsonElement(entries.map { it.index }))
                            },
                        )
                    }
                }
            }
            put("remaining", McpToolExecutor.macroJson(soFar.remaining))
            put("remainingAfterPlanned", McpToolExecutor.macroJson(view.summary.remaining))
            if (!summaryOnly) {
                // Future-only views historically expose the pre-log total under consumed.
                put("consumed", McpToolExecutor.macroJson(if (view.isFuture) view.summary.consumed else soFar.consumed))
                put("consumedIncludesPlanned", view.isFuture)
            }
            if (includeMeals) {
                putJsonArray("meals") {
                    view.meals.forEach { add(overlayMeal(it, it.date.atTime(it.meal.time) > now, summaryOnly, foods, selected)) }
                }
            }
        }

    fun coachContext(
        input: CoachInput,
        today: LocalDate,
        capturedAt: String,
        simulationMode: Boolean,
        includeMarkdown: Boolean,
    ): JsonObject =
        buildJsonObject {
            put("today", today.toString())
            put("snapshotCapturedAt", capturedAt)
            put("simulationMode", simulationMode)
            put("dietProfile", input.diet.profile.name)
            put("dietNotes", input.diet.notes)
            put("plan", CoachJsonFormatters.planJson(input))
            input.activePhase?.let { put("activePhase", CoachJsonFormatters.activePhaseJson(it, today)) }
            input.snapshot?.let { put("metabolism", CoachJsonFormatters.metabolismJson(it)) }
            put("guardrails", CoachJsonFormatters.guardrailsJson(input))
            put("watchNutrients", CoachJsonFormatters.nutrientsJson(input))
            put("days", CoachJsonFormatters.coachDaysJson(input))
            if (includeMarkdown) put("markdown", CoachSummary.markdown(input))
        }

    fun pantryAndPresets(
        snapshot: SyncSnapshotV1,
        simulationMode: Boolean,
        saved: List<SearchFoodHit>,
        selected: List<Nutrient> = emptyList(),
    ): JsonObject {
        val allowed = selected.mapTo(mutableSetOf()) { it.key }
        return buildJsonObject {
            put("snapshotCapturedAt", snapshot.capturedAt)
            put("simulationMode", simulationMode)
            put("isInventory", false)
            put("memory", SyncJson.encodeToJsonElement(snapshot.records()))
            put("observedHabits", SyncJson.encodeToJsonElement(snapshot.habits()))
            put("customFoods", SyncJson.encodeToJsonElement(saved))
            putJsonArray("presets") {
                snapshot.presets.forEach { preset ->
                    add(
                        buildJsonObject {
                            put("ref", "preset:${preset.id}")
                            put("id", preset.id)
                            put("name", preset.name)
                            put("itemCount", preset.items.size)
                            put(
                                "items",
                                SyncJson.encodeToJsonElement(
                                    preset.items.map { item ->
                                        if (allowed.isEmpty()) {
                                            item.copy(nutrientsPer100g = emptyMap())
                                        } else {
                                            item.copy(nutrientsPer100g = item.nutrientsPer100g.filterKeys { it in allowed })
                                        }
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            putJsonArray("foodMemory") {
                snapshot.foodMemory.forEach { mem ->
                    add(
                        buildJsonObject {
                            put("ref", "mem:${mem.canonicalKey}")
                            put("name", mem.preferredName)
                            put("typicalGrams", mem.typicalGrams)
                            if (mem.updatedMs > 0) put("updatedAtMs", mem.updatedMs)
                            put("weightState", mem.weightState.name)
                            put("kcalPer100g", mem.kcalPer100g)
                            put("proteinPer100g", mem.proteinPer100g)
                            put("carbsPer100g", mem.carbsPer100g)
                            put("fatPer100g", mem.fatPer100g)
                            if (allowed.isNotEmpty()) {
                                val filtered = mem.nutrientsPer100g.filterKeys { it in allowed }
                                if (filtered.isNotEmpty()) put("nutrientsPer100g", SyncJson.encodeToJsonElement(filtered))
                            }
                        },
                    )
                }
            }
        }
    }

    fun fitResult(
        proposal: MealPlanProposal,
        fitted: MealPlanProposal?,
        target: MealPlanNumbers,
        refs: List<String?>,
        selected: List<Nutrient>,
    ): JsonObject {
        val active = fitted ?: proposal
        return buildJsonObject {
            put("improved", fitted != null)
            put("nutrients", nutrientDetails(active.items.map { it.item }, selected))
            put("withinTolerance", target.isMetBy(active.totals))
            put("originalTotals", McpToolExecutor.macroJson(proposal.totals))
            put("fittedTotals", McpToolExecutor.macroJson(active.totals))
            put("originalDrift", target.drift(proposal.totals))
            put("fittedDrift", target.drift(active.totals))
            putJsonArray("items") {
                active.items.forEachIndexed { i, entry ->
                    add(
                        buildJsonObject {
                            refs[i]?.let { put("ref", it) }
                            put("name", entry.item.name)
                            put("pinned", entry.pinned)
                            put("nutrients", nutrientDetails(listOf(entry.item), selected))
                            put("originalGrams", proposal.items[i].item.grams)
                            put("fittedGrams", entry.item.grams)
                            put("weightState", entry.item.weightState.name)
                        },
                    )
                }
            }
        }
    }

    fun syncStatus(
        simulationMode: Boolean,
        snapshot: SyncSnapshotV1?,
        pendingCount: Int,
        commandId: String?,
        specific: StoredCommandStatus?,
        recent: List<StoredCommandStatus>,
        includeRecent: Boolean = true,
    ): JsonObject =
        buildJsonObject {
            put("simulationMode", simulationMode)
            put("hasSnapshot", snapshot != null)
            snapshot?.let {
                put("deviceId", it.deviceId)
                put("syncEpoch", it.syncEpoch)
                put("snapshotRevision", it.snapshotRevision)
                put("snapshotCapturedAt", it.capturedAt)
                put("zoneId", it.zoneId)
            }
            put("pendingInboxCount", pendingCount)
            if (commandId != null) {
                put("command", specific?.let(::statusJson) ?: JsonPrimitive("NOT_FOUND"))
            } else if (includeRecent) {
                putJsonArray("recentCommands") { recent.forEach { add(statusJson(it)) } }
            }
        }

    private fun overlayMeal(
        entry: OverlayMeal,
        planned: Boolean,
        summaryOnly: Boolean,
        foods: Map<String, CustomFood>,
        selected: List<Nutrient>,
    ): JsonObject =
        buildJsonObject {
            entry.mealId?.let { put("mealId", it) }
            entry.commandId?.let { put("commandId", it) }
            put("pendingSync", entry.pendingSync)
            put("date", entry.date.toString())
            put("time", entry.meal.time.format(timeFormat))
            put("title", entry.meal.title)
            put("status", entry.meal.status.name)
            put("timing", if (planned) "planned" else "eaten")
            entry.meal.groupId?.let { put("groupId", it) }
            put("totals", McpToolExecutor.macroJson(entry.meal.totals))
            if (summaryOnly) return@buildJsonObject
            if (selected.isNotEmpty()) put("nutrients", nutrientDetails(entry.meal.items, selected))
            put("fingerprint", entry.fingerprint)
            putJsonArray("items") {
                entry.meal.items.forEachIndexed { index, item ->
                    add(
                        buildJsonObject {
                            put("index", index)
                            if (selected.isNotEmpty()) put("nutrients", nutrientDetails(listOf(item), selected))
                            put("foodKey", item.foodKey)
                            put("name", item.name)
                            put("grams", item.grams)
                            put("weightState", item.weightState.name)
                            put("source", item.source.name)
                            foods[item.foodKey]?.let {
                                put("provenance", it.provenance)
                                if (it.saved) put("ref", item.foodKey)
                            }
                            put("isAddedFat", item.isAddedFat)
                            put("kcal", item.nutrients.kcal)
                            put("protein", item.nutrients.protein)
                            put("carbs", item.nutrients.carbs)
                            put("fat", item.nutrients.fat)
                        },
                    )
                }
            }
        }

    private fun statusJson(status: StoredCommandStatus): JsonObject =
        buildJsonObject {
            put("commandId", status.commandId)
            put("syncEpoch", status.syncEpoch)
            put("status", status.status)
            status.resolvedMealId?.let { put("resolvedMealId", it) }
            status.message?.let { put("message", it) }
            put("createdAt", status.createdAt)
            status.processedAt?.let { put("processedAt", it) }
        }
}

internal object CoachJsonFormatters {
    fun planJson(input: CoachInput) =
        buildJsonObject {
            put("mode", input.plan.mode.name)
            put("goalDirection", input.plan.goal.direction.name)
            put("weeklyRatePct", input.plan.goal.weeklyRatePct)
            input.plan.goal.targetWeightKg
                ?.let { put("targetWeightKg", it) }
        }

    fun activePhaseJson(
        phase: dev.antomanc.kateki.core.model.Phase,
        today: LocalDate,
    ) = buildJsonObject {
        put("id", phase.id)
        put("kind", phase.kind.name)
        put("strategy", phase.strategy.name)
        put("startDate", phase.startDate.toString())
        phase.targetWeightKg?.let { put("targetWeightKg", it) }
        put("effectiveActiveWeeks", phase.effectiveActiveWeeks(today))
        put("onDietBreak", phase.isOnDietBreak(today))
    }

    fun metabolismJson(snap: dev.antomanc.kateki.core.model.MetabolicSnapshot) =
        buildJsonObject {
            snap.latestRawKg?.let { put("latestRawKg", it) }
            snap.latestEwmaKg?.let { put("latestEwmaKg", it) }
            snap.weeklyWeightDeltaKg?.let { put("weeklyWeightDeltaKg", it) }
            snap.estimatedTdee?.let { put("estimatedTdeeKcal", it) }
            put("estimator", "ekf")
            put("validIntakeDays", snap.validIntakeDays)
            put("weighInCount", snap.weighInCount)
            snap.heldTdee?.let { put("heldTdeeKcal", it) }
            snap.expenditureState?.let { state ->
                put("modelSdKcal", state.modelSdKcal)
                put("densityKcalPerKg", state.densityKcalPerKg)
            }
            put("confidence", snap.confidence.name)
            put("inTransitionGraceWindow", snap.inTransitionGraceWindow)
            put("weeklyAvgKcal", snap.weeklySummary.avgKcal)
            put("weeklyAdherencePct", snap.weeklySummary.adherencePct)
        }

    fun guardrailsJson(input: CoachInput) =
        kotlinx.serialization.json.buildJsonArray {
            input.guardrails?.active.orEmpty().forEach { g ->
                add(
                    buildJsonObject {
                        put("kind", g.kind.name)
                        put("level", g.level.name)
                        put("key", g.key)
                    },
                )
            }
        }

    fun nutrientsJson(input: CoachInput) =
        kotlinx.serialization.json.buildJsonArray {
            input.nutrients?.watch.orEmpty().forEach { status ->
                add(
                    buildJsonObject {
                        put("key", status.nutrient.key)
                        put(
                            "unit",
                            status.nutrient.unit.name
                                .lowercase(),
                        )
                        put("standing", status.standing.name)
                        status.average?.let { put("dailyAverage", it) }
                        put("coverage", status.coverage)
                    },
                )
            }
        }

    fun coachDaysJson(input: CoachInput) =
        kotlinx.serialization.json.buildJsonArray {
            input.days.forEach { day ->
                val summary = NutritionCalculator.summary(day.meals, day.targets)
                add(
                    buildJsonObject {
                        put("date", day.date.toString())
                        day.kind?.let { put("dayKind", it.name) }
                        day.weightKg?.let { put("weightKg", it) }
                        put("target", McpToolExecutor.macroJson(day.targets.kcal, day.targets.protein, day.targets.carbs, day.targets.fat))
                        put("consumed", McpToolExecutor.macroJson(summary.consumed))
                        put("mealCount", day.meals.size)
                    },
                )
            }
        }
}
