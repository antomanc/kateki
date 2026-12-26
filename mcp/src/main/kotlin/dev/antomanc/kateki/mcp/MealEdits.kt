package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.MAX_BATCH_CHANGES
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncOverlayState
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.macroJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

internal fun invalid(message: String): Nothing = throw WriteConflict("INVALID_REQUEST", message)

private fun <T> SyncValidationResult<T>.checked(): T =
    when (this) {
        is SyncValidationResult.Invalid -> invalid(reason)
        is SyncValidationResult.Valid -> value
    }

internal class MealEdits(private val store: StateStore, private val writer: McpWriteTools, private val clock: Clock) {
    suspend fun execute(args: JsonObject): ToolCallResult {
        val state = store.currentOverlay() ?: return McpToolExecutor.noSnapshotError()
        val raw = (args["changes"] as? JsonArray) ?: invalid("Provide changes.")
        if (raw.size !in 1..MAX_BATCH_CHANGES) invalid("Provide 1 to $MAX_BATCH_CHANGES meal changes.")
        val preview = args.bool("preview") == true
        val selected = args.nutrientSelection()
        val foods = mutableListOf<CustomFood>()
        val changes = raw.map { change(it as? JsonObject ?: invalid("Invalid change."), state, foods) }
        val targets = changes.mapNotNull { it.targetOrNull() }
        if (targets.distinct().size != targets.size) invalid("Combine edits to the same meal in a single change.")
        val command = group(changes, state, args.str("idempotency_key"))
        val outcome = store.enqueue(command, intent("edit_meal", args), preview, foods)
        return ToolCallResult(
            buildJsonObject {
                put("commandId", outcome.command.commandId)
                put("deduplicated", outcome.deduplicated)
                put("simulationMode", store.simulationMode)
                outcome.cancelledPendingCommandId?.let {
                    put("updatedPendingCommandId", it)
                    put("status", "APPLIED_IN_INBOX")
                }
                putJsonArray("changes") {
                    changes.forEach { change ->
                        val draft = change.newDraft()
                        add(
                            buildJsonObject {
                                put(
                                    "operation",
                                    when (change) {
                                        is SyncCommand.QueueMeal -> "add"
                                        is SyncCommand.DeleteMeal -> "delete"
                                        else -> "edit"
                                    },
                                )
                                if (draft != null) {
                                    put("title", draft.title)
                                    put("time", draft.time)
                                    put("date", draft.date)
                                    put("fingerprint", SyncFingerprint.of(draft))
                                    put("totals", macroJson(draft.toDomain(0).totals))
                                    put("nutrients", nutrientDetails(draft.toDomain(0).items, selected))
                                }
                            },
                        )
                    }
                }
                put("days", projectedDays(state, changes))
            },
        )
    }

    private fun group(changes: List<SyncCommand>, state: SyncOverlayState, key: String?): SyncCommand {
        return when (val first = changes.singleOrNull()) {
            is SyncCommand.QueueMeal -> {
                first.copy(idempotencyKey = key)
            }

            is SyncCommand.DeleteMeal -> {
                first.copy(idempotencyKey = key)
            }

            is SyncCommand.ReplaceMeal -> {
                first.copy(idempotencyKey = key)
            }

            else -> {
                SyncCommand.MealBatch(
                    UUID.randomUUID().toString(),
                    state.snapshot.syncEpoch,
                    clock.instant().toString(),
                    key,
                    changes,
                )
            }
        }
    }

    private suspend fun change(obj: JsonObject, state: SyncOverlayState, foods: MutableList<CustomFood>): SyncCommand {
        val id = UUID.randomUUID().toString()
        val epoch = state.snapshot.syncEpoch
        val now = clock.instant().toString()
        val op = obj.str("operation")
        if (op == "add") return SyncCommand.QueueMeal(id, epoch, now, meal = writer.resolveDraft(obj, state.snapshot, foods).checked())
        val entry = state.meals.singleOrNull { it.matches(obj) } ?: conflict()
        if (entry.fingerprint != obj.str("expected_fingerprint")) conflict()
        val target =
            entry.commandId?.let { SyncMealTarget.PendingCommand(it, entry.fingerprint) }
                ?: SyncMealTarget.SyncedMeal(requireNotNull(entry.mealId), entry.date.toString(), entry.fingerprint)
        if (op == "delete") return SyncCommand.DeleteMeal(id, epoch, now, target = target)
        if (op != "edit") invalid("Choose add, edit or delete.")
        val original = entry.meal.asDraft(entry.date)
        val additions = if ("items" in obj) writer.resolveItems(obj, state.snapshot, foods).checked() else emptyList()
        val combined = original.editItems(obj) + additions
        val reordered = applyReorder(combined, obj["reorder"])
        val updated =
            original.copy(
                date = obj.str("date") ?: original.date,
                title = obj.str("title") ?: original.title,
                time = obj.str("time") ?: original.time,
                groupId = if ("group_id" in obj) obj.str("group_id") else original.groupId,
                items = reordered,
            )
        val draft = SyncValidation.validateDraft(updated, LocalDate.now(clock.withZone(state.zoneId))).checked()
        if (draft == original) invalid("No change to the meal.")
        return SyncCommand.ReplaceMeal(id, epoch, now, target = target, replacement = draft, original = original)
    }

    private fun projectedDays(state: SyncOverlayState, changes: List<SyncCommand>): JsonObject {
        val today = LocalDate.now(clock.withZone(state.zoneId))
        val before = state.meals.toMutableList()
        val dates = mutableSetOf<LocalDate>()
        for (change in changes) {
            val index = before.indexOfFirst { it.isTarget(change.targetOrNull()) }
            if (index >= 0) dates += before.removeAt(index).date
        }
        val drafts = changes.mapNotNull { it.newDraft() }
        dates += drafts.map { LocalDate.parse(it.date) }
        return buildJsonObject {
            dates.forEach { date ->
                val day = state.dayView(date, today)
                val meals =
                    before.filter { it.date == date }.map { it.meal } +
                        drafts.filter { it.date == date.toString() }.map {
                            it
                                .toDomain(
                                    0,
                                )
                        }
                val summary = NutritionCalculator.summary(meals, day.targets.targets)
                putJsonObject(date.toString()) {
                    put("before", macroJson(day.summary.consumed))
                    put("after", macroJson(summary.consumed))
                    put("remaining", macroJson(summary.remaining))
                }
            }
        }
    }
}

private fun dev.antomanc.kateki.core.sync.OverlayMeal.matches(obj: JsonObject): Boolean =
    when {
        "meal_id" in obj && "command_id" !in obj -> mealId != null && mealId == obj.str("meal_id")
        "command_id" in obj && "meal_id" !in obj -> commandId != null && commandId == obj.str("command_id")
        else -> false
    }

internal fun dev.antomanc.kateki.core.sync.OverlayMeal.isTarget(target: SyncMealTarget?): Boolean =
    when (target) {
        is SyncMealTarget.SyncedMeal -> mealId == target.mealId
        is SyncMealTarget.PendingCommand -> commandId == target.commandId
        null -> false
    }

internal fun SyncCommand.targetOrNull(): SyncMealTarget? =
    when (this) {
        is SyncCommand.ReplaceMeal -> target
        is SyncCommand.DeleteMeal -> target
        else -> null
    }

internal fun SyncCommand.newDraft(): SyncMealDraft? =
    when (this) {
        is SyncCommand.ReplaceMeal -> replacement
        is SyncCommand.QueueMeal -> meal
        else -> null
    }

private fun SyncMealDraft.editItems(obj: JsonObject): List<dev.antomanc.kateki.core.sync.SyncMealItem> {
    val remove =
        when (val raw = obj["remove_indices"]) {
            null -> emptySet()
            is JsonArray -> raw.map { (it as? JsonPrimitive)?.intOrNull ?: invalid("Invalid index.") }.toSet()
            else -> invalid("Use an array of indices.")
        }
    val grams = (obj["set_grams"] ?: JsonObject(emptyMap())) as? JsonObject ?: invalid("Use a map of indices to grams.")
    val valid = items.indices.map(Int::toString) - remove.map(Int::toString).toSet()
    if (remove.any { it !in items.indices } || !valid.containsAll(grams.keys)) invalid("Invalid or conflicting item indices.")
    return items.mapIndexedNotNull { i, item ->
        when {
            i in remove -> null
            i.toString() in grams -> item.copy(grams = (grams[i.toString()] as? JsonPrimitive)?.doubleOrNull ?: invalid("Invalid grams."))
            else -> item
        }
    }
}

private fun applyReorder(
    items: List<dev.antomanc.kateki.core.sync.SyncMealItem>,
    raw: kotlinx.serialization.json.JsonElement?,
): List<dev.antomanc.kateki.core.sync.SyncMealItem> {
    if (raw == null) return items
    if (raw !is JsonArray) invalid("reorder must be an array of indices.")
    val order = raw.map { (it as? JsonPrimitive)?.intOrNull ?: invalid("Invalid reorder index.") }
    if (order.size != items.size || order.toSet() != items.indices.toSet()) {
        invalid("reorder must be a permutation of 0..${items.lastIndex}.")
    }
    return order.map { items[it] }
}

internal fun editSchema() =
    McpToolSchemas.tool(
        "edit_meal",
        "[WRITE — supports preview=true] Use when changing meal title/time/date, removing or reordering items, " +
            "or batching multiple meal add/edit/delete operations atomically. " +
            "Edit applies remove_indices/set_grams, appends items, then applies optional reorder.",
        buildJsonObject {
            putJsonObject("idempotency_key") { put("type", "string") }
            putJsonObject("changes") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("operation") {
                            put("type", "string")
                            putJsonArray("enum") {
                                add(kotlinx.serialization.json.JsonPrimitive("add"))
                                add(kotlinx.serialization.json.JsonPrimitive("edit"))
                                add(kotlinx.serialization.json.JsonPrimitive("delete"))
                            }
                            put("description", "'add', 'edit', or 'delete'.")
                        }
                        listOf("date", "time", "title", "group_id", "meal_id", "command_id", "expected_fingerprint").forEach {
                            putJsonObject(it) { put("type", "string") }
                        }
                        put("items", McpToolSchemas.mealItemsArraySchema())
                        putJsonObject("remove_indices") {
                            put("type", "array")
                            putJsonObject("items") { put("type", "integer") }
                        }
                        putJsonObject("set_grams") {
                            put("type", "object")
                            putJsonObject("additionalProperties") { put("type", "number") }
                        }
                        putJsonObject("reorder") {
                            put("type", "array")
                            put("description", "Permutation of 0..N-1 over post-edit items.")
                            putJsonObject("items") { put("type", "integer") }
                        }
                    }
                }
            }
        },
        listOf("changes"),
    )
