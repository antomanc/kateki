package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.fitPortions
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.OverlayDayView
import dev.antomanc.kateki.core.sync.OverlayMeal
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.core.sync.toSyncItem
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.errorResult
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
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
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

internal class MealAdjustment(private val store: StateStore, private val clock: Clock) {
    suspend fun execute(args: JsonObject): ToolCallResult = change(args, emptyList())

    suspend fun append(args: JsonObject, writer: McpWriteTools): ToolCallResult {
        val snapshot = store.currentSnapshot() ?: return errorResult("Sync the diary first.")
        val foods = mutableListOf<CustomFood>()
        return when (val result = writer.resolveItems(args, snapshot, foods)) {
            is SyncValidationResult.Invalid -> {
                errorResult(result.reason)
            }

            is SyncValidationResult.Valid -> {
                if (foods.isNotEmpty()) return errorResult("Use a saved custom food reference or omit source.")
                change(args, result.value)
            }
        }
    }

    private suspend fun change(args: JsonObject, additions: List<SyncMealItem>): ToolCallResult {
        val mealId = args.str("meal_id")
        val commandId = args.str("command_id")
        if ((mealId == null) == (commandId == null)) return errorResult("Provide exactly one meal_id or command_id.")
        val selected = args.nutrientSelection()
        val preview = args.bool("preview") == true
        val key = args.str("idempotency_key")?.takeUnless { preview || it.isBlank() }
        return store.adjust(key, intent(if (additions.isEmpty()) "adjust_meal" else "add_meal_items", args)) { overlay, enqueue ->
            val entry =
                overlay.meals.singleOrNull {
                    if (commandId != null) it.commandId == commandId else it.mealId == mealId
                }
            if (entry == null || entry.fingerprint != args.str("expected_fingerprint") || entry.meal.status != MealStatus.READY) {
                return@adjust errorResult("CONFLICT: refresh get_day and use a READY meal with its current fingerprint.")
            }
            val today = LocalDate.now(clock.withZone(overlay.zoneId))
            val day = overlay.dayView(entry.date, today)
            val draft =
                when (val result = replacement(args, entry, day, today, additions)) {
                    is SyncValidationResult.Invalid -> return@adjust errorResult(result.reason)
                    is SyncValidationResult.Valid -> result.value
                }
            val target =
                entry.commandId?.let { SyncMealTarget.PendingCommand(it, entry.fingerprint) }
                    ?: SyncMealTarget.SyncedMeal(requireNotNull(entry.mealId), entry.date.toString(), entry.fingerprint)
            val command =
                SyncCommand.ReplaceMeal(
                    UUID.randomUUID().toString(),
                    overlay.snapshot.syncEpoch,
                    clock.instant().toString(),
                    key,
                    target,
                    draft,
                    original = entry.meal.asDraft(entry.date),
                )
            val outcome = if (preview) null else enqueue(command)
            response(day, entry, draft, outcome, selected)
        }
    }

    private fun replacement(
        args: JsonObject,
        entry: OverlayMeal,
        day: OverlayDayView,
        today: LocalDate,
        additions: List<SyncMealItem>,
    ): SyncValidationResult<SyncMealDraft> {
        val items = entry.meal.items
        if (additions.isNotEmpty()) {
            val draft =
                SyncMealDraft(
                    entry.date.toString(),
                    entry.meal.time.toString(),
                    entry.meal.title,
                    entry.meal.groupId,
                    items.map { it.toSyncItem() } + additions,
                )
            return SyncValidation.validateDraft(draft, today)
        }
        if (listOf("target_kcal", "target_day_kcal", "set_grams").count { it in args } != 1) {
            return SyncValidationResult.Invalid("Choose target_kcal, target_day_kcal or set_grams.")
        }
        val adjusted =
            if ("set_grams" in args) {
                setGrams(args, items) ?: return SyncValidationResult.Invalid("Use set_grams with valid item indices and no pins.")
            } else {
                val other = day.summary.consumed.kcal - entry.meal.totals.kcal
                val target = args.int("target_kcal") ?: args.int("target_day_kcal")?.takeIf { it > other }?.minus(other)
                if (target == null || target <= 0) return SyncValidationResult.Invalid("Target must leave positive kcal for this meal.")
                fit(args, items, target) ?: return SyncValidationResult.Invalid("No fit within tolerance. Check pins and target.")
            }
        if (adjusted == items) return SyncValidationResult.Invalid("No change to the current portions.")
        val draft =
            SyncMealDraft(
                entry.date.toString(),
                entry.meal.time.toString(),
                entry.meal.title,
                entry.meal.groupId,
                adjusted.map { it.toSyncItem() },
            )
        return SyncValidation.validateDraft(draft, today)
    }

    private fun setGrams(args: JsonObject, items: List<MealItem>): List<MealItem>? {
        val changes = args["set_grams"] as? JsonObject ?: return null
        if ("pinned_indices" in args || changes.keys.any { it.toIntOrNull() !in items.indices || it.toInt().toString() != it }) return null
        return items.mapIndexed { i, item ->
            val raw = changes[i.toString()] ?: return@mapIndexed item
            item.copy(grams = (raw as? JsonPrimitive)?.doubleOrNull ?: return null)
        }
    }

    private fun fit(args: JsonObject, items: List<MealItem>, kcal: Int): List<MealItem>? {
        val raw = args["pinned_indices"] ?: JsonArray(emptyList())
        if (raw !is JsonArray) return null
        val pins = raw.map { (it as? JsonPrimitive)?.intOrNull ?: return null }.toSet()
        if (pins.any { it !in items.indices }) return null
        val target = MealPlanNumbers(kcal = kcal)
        val proposal = MealPlanProposal("Adjust", items.mapIndexed { i, item -> PlannedIngredient(item, i in pins) }, "")
        return proposal.fitPortions(target)?.takeIf { target.isMetBy(it.totals) }?.asMealItems()
    }

    private fun response(
        day: OverlayDayView,
        entry: OverlayMeal,
        draft: SyncMealDraft,
        outcome: EnqueueOutcome?,
        selected: List<dev.antomanc.kateki.core.model.Nutrient>,
    ): ToolCallResult {
        val updated = draft.toDomain(entry.meal.id)
        val summary = NutritionCalculator.summary(day.meals.map { if (it === entry) updated else it.meal }, day.targets.targets)
        return ToolCallResult(
            buildJsonObject {
                put("simulationMode", store.simulationMode)
                put("preview", outcome == null)
                outcome?.let {
                    put("commandId", it.command.commandId)
                    put("pendingCommandId", it.cancelledPendingCommandId ?: it.command.commandId)
                    put("fingerprint", SyncFingerprint.of(draft))
                }
                put("totals", macroJson(updated.totals))
                put("nutrients", nutrientDetails(updated.items, selected))
                put("dayTotals", macroJson(summary.consumed))
                put("remainingAfterPlanned", macroJson(summary.remaining))
                putJsonArray("changes") {
                    updated.items.forEachIndexed { index, item ->
                        val before =
                            entry.meal.items
                                .getOrNull(index)
                                ?.grams ?: 0.0
                        if (item.grams != before) {
                            add(
                                buildJsonObject {
                                    put("index", index)
                                    put("name", item.name)
                                    put("originalGrams", before)
                                    put("grams", item.grams)
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

internal fun adjustmentRetry(previous: SyncCommand, epoch: String): ToolCallResult {
    if (previous !is SyncCommand.ReplaceMeal || previous.syncEpoch != epoch) return errorResult("Idempotency key already used.")
    return ToolCallResult(
        buildJsonObject {
            put("commandId", previous.commandId)
            put("deduplicated", true)
            put("fingerprint", SyncFingerprint.of(previous.replacement))
            put("totals", macroJson(previous.replacement.toDomain(0).totals))
        },
    )
}
