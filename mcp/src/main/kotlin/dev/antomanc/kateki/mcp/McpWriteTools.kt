package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.errorResult
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.macroJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.noSnapshotError
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.parseMealItemInput
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.todayFor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** Handles write MCP tools that enqueue validated commands into [StateStore]'s durable inbox. */
internal class McpWriteTools(
    private val store: StateStore,
    private val resolver: FoodResolver,
    private val clock: Clock,
) {
    suspend fun queueMeal(args: JsonObject): ToolCallResult {
        val snapshot = store.currentSnapshot() ?: return noSnapshotError()
        val foods = mutableListOf<CustomFood>()
        val draft =
            when (val res = resolveDraft(args, snapshot, foods)) {
                is SyncValidationResult.Invalid -> return errorResult(res.reason)
                is SyncValidationResult.Valid -> res.value
            }
        val command =
            SyncCommand.QueueMeal(
                commandId = UUID.randomUUID().toString(),
                syncEpoch = snapshot.syncEpoch,
                createdAt = Instant.now(clock).toString(),
                idempotencyKey = args.str("idempotency_key"),
                meal = draft,
            )
        val selected = args.nutrientSelection()
        val outcome = store.enqueue(command, intent("queue_meal", args), args.bool("preview") == true, foods)
        val queued = (outcome.command as? SyncCommand.QueueMeal)?.meal ?: return errorResult("Idempotency key already used.")
        val totals = NutritionCalculator.mealTotals(queued.items.mapIndexed { i, item -> item.toDomain(i.toLong() + 1L) })
        return ToolCallResult(
            buildJsonObject {
                put("commandId", outcome.command.commandId)
                put("status", StateStore.STATUS_QUEUED)
                put("deduplicated", outcome.deduplicated)
                put("simulationMode", store.simulationMode)
                put("date", queued.date)
                put("time", queued.time)
                put("title", queued.title)
                put("fingerprint", SyncFingerprint.of(queued))
                put("totals", macroJson(totals))
                put("itemCount", queued.items.size)
                put("nutrients", nutrientDetails(queued.toDomain(0).items, selected))
            },
        )
    }

    suspend fun deleteOrReplaceMeal(args: JsonObject): ToolCallResult {
        val snapshot = store.currentSnapshot() ?: return noSnapshotError()
        val foods = mutableListOf<CustomFood>()
        val op = args.str("operation")?.lowercase()
        if (op != "delete" && op != "replace") return errorResult("operation must be 'delete' or 'replace'.")
        val target =
            when (val parsed = resolveTarget(args)) {
                is SyncValidationResult.Invalid -> return errorResult(parsed.reason)
                is SyncValidationResult.Valid -> parsed.value
            }
        val command: SyncCommand =
            if (op == "delete") {
                SyncCommand.DeleteMeal(
                    commandId = UUID.randomUUID().toString(),
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = Instant.now(clock).toString(),
                    idempotencyKey = args.str("idempotency_key"),
                    target = target,
                )
            } else {
                val repObj =
                    args["replacement"] as? JsonObject
                        ?: return errorResult("'replacement' object is required when operation = 'replace'.")
                val draft =
                    when (val res = resolveDraft(repObj, snapshot, foods)) {
                        is SyncValidationResult.Invalid -> return errorResult(res.reason)
                        is SyncValidationResult.Valid -> res.value
                    }
                SyncCommand.ReplaceMeal(
                    commandId = UUID.randomUUID().toString(),
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = Instant.now(clock).toString(),
                    idempotencyKey = args.str("idempotency_key"),
                    target = target,
                    replacement = draft,
                )
            }
        val selected = args.nutrientSelection()
        val outcome = store.enqueue(command, intent("delete_or_replace_meal", args), args.bool("preview") == true, foods)
        return ToolCallResult(
            buildJsonObject {
                put("commandId", outcome.command.commandId)
                put("operation", op)
                (outcome.command as? SyncCommand.ReplaceMeal)?.replacement?.let {
                    put("totals", macroJson(it.toDomain(0).totals))
                    put("nutrients", nutrientDetails(it.toDomain(0).items, selected))
                    put("fingerprint", SyncFingerprint.of(it))
                }
                put("deduplicated", outcome.deduplicated)
                put("simulationMode", store.simulationMode)
                put("status", if (outcome.cancelledPendingCommandId != null) "APPLIED_IN_INBOX" else StateStore.STATUS_QUEUED)
                outcome.cancelledPendingCommandId?.let { put("updatedPendingCommandId", it) }
            },
        )
    }

    suspend fun setDayKind(args: JsonObject): ToolCallResult {
        val snapshot = store.currentSnapshot() ?: return noSnapshotError()
        val dateRaw = args.str("date") ?: return errorResult("Missing required 'date'.")
        val kind =
            args.str("kind")?.let { runCatching { DayKind.valueOf(it) }.getOrNull() }
                ?: return errorResult("Invalid 'kind'; use TRAINING or REST.")
        val today = todayFor(snapshot, clock)
        val validDate =
            when (val r = SyncValidation.validateDayKindDate(dateRaw, today)) {
                is SyncValidationResult.Invalid -> return errorResult(r.reason)
                is SyncValidationResult.Valid -> r.value
            }
        val command =
            SyncCommand.SetDayKind(
                commandId = UUID.randomUUID().toString(),
                syncEpoch = snapshot.syncEpoch,
                createdAt = Instant.now(clock).toString(),
                idempotencyKey = args.str("idempotency_key"),
                date = validDate.toString(),
                kind = kind,
            )
        val outcome = store.enqueue(command, intent("set_day_kind", args), args.bool("preview") == true)
        return ToolCallResult(
            buildJsonObject {
                put("commandId", outcome.command.commandId)
                put("status", StateStore.STATUS_QUEUED)
                put("deduplicated", outcome.deduplicated)
                put("simulationMode", store.simulationMode)
                put("date", validDate.toString())
                put("kind", kind.name)
            },
        )
    }

    suspend fun queueWeight(args: JsonObject): ToolCallResult {
        val snapshot = store.currentSnapshot() ?: return noSnapshotError()
        val dateRaw = args.str("date") ?: return errorResult("Missing required 'date'.")
        val weightKg = args.dbl("weight_kg") ?: return errorResult("Missing required 'weight_kg'.")
        val zoneId = runCatching { ZoneId.of(snapshot.zoneId) }.getOrDefault(ZoneId.systemDefault())
        val today = LocalDate.now(clock.withZone(zoneId))
        val parsedDate = runCatching { LocalDate.parse(dateRaw) }.getOrNull() ?: return errorResult("Invalid ISO date: $dateRaw")
        val measuredAtMs =
            args["measured_at_ms"]?.jsonPrimitive?.longOrNull ?: defaultMeasuredAtMs(parsedDate, today, zoneId)
        val validDate =
            when (val r = SyncValidation.validateWeight(dateRaw, weightKg, measuredAtMs, today, zoneId, clock.millis())) {
                is SyncValidationResult.Invalid -> return errorResult(r.reason)
                is SyncValidationResult.Valid -> r.value
            }
        val command =
            SyncCommand.QueueWeight(
                commandId = UUID.randomUUID().toString(),
                syncEpoch = snapshot.syncEpoch,
                createdAt = Instant.now(clock).toString(),
                idempotencyKey = args.str("idempotency_key"),
                date = validDate.toString(),
                weightKg = weightKg,
                measuredAtMs = measuredAtMs,
            )
        val outcome = store.enqueue(command, intent("queue_weight", args), args.bool("preview") == true)
        return ToolCallResult(
            buildJsonObject {
                put("commandId", outcome.command.commandId)
                put("status", StateStore.STATUS_QUEUED)
                put("deduplicated", outcome.deduplicated)
                put("simulationMode", store.simulationMode)
                put("date", validDate.toString())
                put("weightKg", weightKg)
                put("measuredAtMs", (outcome.command as SyncCommand.QueueWeight).measuredAtMs)
            },
        )
    }

    suspend fun resolveDraft(
        obj: JsonObject,
        snapshot: SyncSnapshotV1,
        foods: MutableList<CustomFood>,
    ): SyncValidationResult<SyncMealDraft> {
        val date = obj.str("date") ?: return SyncValidationResult.Invalid("Missing required 'date'.")
        val time = obj.str("time") ?: return SyncValidationResult.Invalid("Missing required 'time'.")
        val title = obj.str("title") ?: return SyncValidationResult.Invalid("Missing required 'title'.")
        val resolvedItems =
            when (val result = resolveItems(obj, snapshot, foods)) {
                is SyncValidationResult.Invalid -> return result
                is SyncValidationResult.Valid -> result.value
            }
        val draft =
            SyncMealDraft(
                date = date,
                time = time,
                title = title,
                groupId = obj.str("group_id"),
                items = resolvedItems,
            )
        return SyncValidation.validateDraft(draft, todayFor(snapshot, clock))
    }

    suspend fun resolveItems(
        obj: JsonObject,
        snapshot: SyncSnapshotV1,
        foods: MutableList<CustomFood>,
    ): SyncValidationResult<List<SyncMealItem>> {
        val rawItems = (obj["items"] as? JsonArray).orEmpty()
        if (rawItems.size > SyncValidation.MAX_ITEMS_PER_MEAL) return SyncValidationResult.Invalid("Too many items.")
        if (rawItems.isEmpty()) return SyncValidationResult.Invalid("'items' must be a non-empty array.")
        val resolvedItems = mutableListOf<SyncMealItem>()
        val needsSavedLookup = rawItems.any { it is JsonObject && ("source" in it || it.bool("save_to_pantry") == true) }
        val existingSaved = if (needsSavedLookup) store.savedFoods(snapshot.syncEpoch).toMutableList() else mutableListOf()
        for ((index, itemObj) in rawItems.withIndex()) {
            val input =
                (itemObj as? JsonObject)?.let { parseMealItemInput(it) }
                    ?: return SyncValidationResult.Invalid("Invalid item at index $index.")
            when (val res = store.resolve(resolver, input, snapshot)) {
                is SyncValidationResult.Invalid -> {
                    return res
                }

                is SyncValidationResult.Valid -> {
                    resolvedItems += attributedItem(itemObj, res.value, foods, snapshot, existingSaved)
                        ?: return SyncValidationResult.Invalid("Invalid source at index $index. Attribute only custom ai items.")
                }
            }
        }
        return SyncValidationResult.Valid(resolvedItems)
    }

    private suspend fun resolveTarget(args: JsonObject): SyncValidationResult<SyncMealTarget> {
        val commandId = args.str("command_id")?.trim()?.takeIf { it.isNotEmpty() }
        if (commandId != null) {
            if ("meal_id" in args) throw WriteConflict("INVALID_REQUEST", "Choose one target.")
            args.str("expected_fingerprint")?.let { return SyncValidationResult.Valid(SyncMealTarget.PendingCommand(commandId, it)) }
            return resolvePendingTarget(commandId)
        }
        val mealId = args.str("meal_id")?.trim()?.takeIf { it.isNotEmpty() }
        val expectedDate = args.str("expected_date")?.trim()?.takeIf { it.isNotEmpty() }
        val expectedFp = args.str("expected_fingerprint")?.trim()?.takeIf { it.isNotEmpty() }
        return if (mealId != null && expectedDate != null && expectedFp != null) {
            SyncValidationResult.Valid(SyncMealTarget.SyncedMeal(mealId, expectedDate, expectedFp))
        } else {
            SyncValidationResult.Invalid("Provide either command_id OR (meal_id + expected_date + expected_fingerprint).")
        }
    }

    private suspend fun resolvePendingTarget(commandId: String): SyncValidationResult<SyncMealTarget> {
        val pending = store.pendingCommands().firstOrNull { it.commandId == commandId }
        val draft =
            when (pending) {
                is SyncCommand.QueueMeal -> pending.meal
                is SyncCommand.ReplaceMeal -> pending.replacement
                else -> null
            }
        return if (draft != null) {
            SyncValidationResult.Valid(SyncMealTarget.PendingCommand(commandId, SyncFingerprint.of(draft)))
        } else {
            SyncValidationResult.Invalid(
                "Command '$commandId' is no longer pending; call get_day and target meal_id + expected_date + expected_fingerprint.",
            )
        }
    }

    private fun defaultMeasuredAtMs(
        date: LocalDate,
        today: LocalDate,
        zoneId: ZoneId,
    ): Long =
        if (date == today) {
            clock.millis()
        } else {
            date
                .atTime(LocalTime.NOON)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }
}
