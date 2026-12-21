package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.PortionGoal
import dev.antomanc.kateki.core.model.PortionRange
import dev.antomanc.kateki.core.model.fitPortions
import dev.antomanc.kateki.core.model.optimize
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.OverlayDayView
import dev.antomanc.kateki.core.sync.OverlayMeal
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.core.sync.toSyncItem
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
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

private data class FitOutcome(
    val draft: SyncMealDraft,
    val ranges: List<PortionRange> = emptyList(),
    val clamped: Map<Int, String> = emptyMap(),
    val unmet: List<String> = emptyList(),
    val withinTolerance: Boolean = true,
)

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
            val fit =
                when (val result = replacement(args, entry, day, today, additions, overlay.snapshot)) {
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
                    fit.draft,
                    original = entry.meal.asDraft(entry.date),
                )
            val outcome = if (preview) null else enqueue(command)
            response(day, entry, fit, outcome, selected)
        }
    }

    private fun replacement(
        args: JsonObject,
        entry: OverlayMeal,
        day: OverlayDayView,
        today: LocalDate,
        additions: List<SyncMealItem>,
        snapshot: SyncSnapshotV1,
    ): SyncValidationResult<FitOutcome> {
        val items = entry.meal.items
        if (additions.isNotEmpty()) return validateFit(FitOutcome(buildDraft(entry, items, additions)), today)
        val solved =
            validateModeArgs(args)?.let { SyncValidationResult.Invalid(it) }
                ?: solveMealChange(args, entry, day, items, snapshot)
        return when (solved) {
            is SyncValidationResult.Invalid -> solved
            is SyncValidationResult.Valid -> validateFit(solved.value, today)
        }
    }

    private fun response(
        day: OverlayDayView,
        entry: OverlayMeal,
        fit: FitOutcome,
        outcome: EnqueueOutcome?,
        selected: List<dev.antomanc.kateki.core.model.Nutrient>,
    ): ToolCallResult {
        val draft = fit.draft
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
                put("meetsConstraints", fit.unmet.isEmpty())
                if (fit.unmet.isNotEmpty()) {
                    putJsonArray("unmet") { fit.unmet.forEach { add(JsonPrimitive(it)) } }
                }
                put("withinTolerance", fit.withinTolerance)
                put("clamped", fit.clamped.isNotEmpty())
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
                        if (item.grams != before || index in fit.clamped) {
                            add(
                                buildJsonObject {
                                    put("index", index)
                                    put("name", item.name)
                                    put("originalGrams", before)
                                    put("grams", item.grams)
                                    fit.clamped[index]?.let { bound ->
                                        put("clamped", bound)
                                        fit.ranges.getOrNull(index)?.let { put("bounds", boundsJson(it)) }
                                    }
                                },
                            )
                        }
                    }
                }
            },
        )
    }
}

private val constraintKeys = listOf("min_kcal", "max_kcal", "min_protein", "max_carbs", "max_fat", "min_fiber", "max_fiber")
private val fitKeys =
    listOf("target_kcal", "target_day_kcal", "target_protein", "target_day_protein", "target_carbs", "target_fat") + constraintKeys

private fun solveMealChange(
    args: JsonObject,
    entry: OverlayMeal,
    day: OverlayDayView,
    items: List<MealItem>,
    snapshot: SyncSnapshotV1,
): SyncValidationResult<FitOutcome> {
    val solved =
        if ("set_grams" in args) {
            val manual = setGrams(args, items) ?: return SyncValidationResult.Invalid("Use set_grams with valid item indices and no pins.")
            FitOutcome(buildDraft(entry, manual))
        } else {
            fitMeal(args, entry, day, snapshot) ?: return SyncValidationResult.Invalid("No fit within tolerance. Check pins and targets.")
        }
    return if (solved.draft.items == items.map { it.toSyncItem() }) {
        SyncValidationResult.Invalid("No change to the current portions.")
    } else {
        SyncValidationResult.Valid(solved)
    }
}

private fun validateModeArgs(args: JsonObject): String? {
    val hasSetGrams = "set_grams" in args
    val hasFit = fitKeys.any { it in args }
    return when {
        hasSetGrams == hasFit -> "Choose either set_grams or target/constraint fields (target_kcal, target_protein, max_fiber, etc.)."
        "target_kcal" in args && "target_day_kcal" in args -> "Choose either target_kcal or target_day_kcal, not both."
        "target_protein" in args && "target_day_protein" in args -> "Choose either target_protein or target_day_protein, not both."
        else -> null
    }
}

private fun validateFit(fit: FitOutcome, today: LocalDate): SyncValidationResult<FitOutcome> =
    when (val v = SyncValidation.validateDraft(fit.draft, today)) {
        is SyncValidationResult.Invalid -> v
        is SyncValidationResult.Valid -> SyncValidationResult.Valid(fit.copy(draft = v.value))
    }

private fun buildDraft(
    entry: OverlayMeal,
    items: List<MealItem>,
    additions: List<SyncMealItem> = emptyList(),
): SyncMealDraft =
    SyncMealDraft(
        entry.date.toString(),
        entry.meal.time.toString(),
        entry.meal.title,
        entry.meal.groupId,
        items.map { it.toSyncItem() } + additions,
    )

private fun setGrams(args: JsonObject, items: List<MealItem>): List<MealItem>? {
    val changes = args["set_grams"] as? JsonObject ?: return null
    if ("pinned_indices" in args || changes.keys.any { it.toIntOrNull() !in items.indices || it.toInt().toString() != it }) return null
    return items.mapIndexed { i, item ->
        val raw = changes[i.toString()] ?: return@mapIndexed item
        item.copy(grams = (raw as? JsonPrimitive)?.doubleOrNull ?: return null)
    }
}

private fun fitMeal(
    args: JsonObject,
    entry: OverlayMeal,
    day: OverlayDayView,
    snapshot: SyncSnapshotV1,
): FitOutcome? {
    val items = entry.meal.items
    val pins = parsePins(args, items.indices) ?: return null
    val target = resolveMealTarget(args, entry, day) ?: return null
    val hasConstraints = constraintKeys.any { it in args }
    if (!hasConstraints && !target.isEmpty) {
        val proposal = MealPlanProposal("Adjust", items.mapIndexed { i, item -> PlannedIngredient(item, i in pins) }, "")
        val fitted = proposal.fitPortions(target)?.takeIf { target.isMetBy(it.totals) }?.asMealItems()
        if (fitted != null) return FitOutcome(buildDraft(entry, fitted), withinTolerance = true)
    }
    return optimizeMealWithBounds(args, entry, items, pins, target, snapshot)
}

private fun parsePins(args: JsonObject, indices: IntRange): Set<Int>? {
    val rawPins = args["pinned_indices"] ?: JsonArray(emptyList())
    if (rawPins !is JsonArray) return null
    val pins = rawPins.map { (it as? JsonPrimitive)?.intOrNull ?: return null }.toSet()
    return pins.takeUnless { it.any { idx -> idx !in indices } }
}

private fun resolveMealTarget(args: JsonObject, entry: OverlayMeal, day: OverlayDayView): MealPlanNumbers? {
    val otherKcal = day.summary.consumed.kcal - entry.meal.totals.kcal
    val otherProtein = day.summary.consumed.protein - entry.meal.totals.protein
    val mealKcal =
        args.int("target_kcal")
            ?: args.int("target_day_kcal")?.let { (it - otherKcal).takeIf { rem -> rem > 0 } ?: return null }
    val mealProtein =
        args.int("target_protein")
            ?: args.int("target_day_protein")?.let { (it - otherProtein).takeIf { rem -> rem > 0 } ?: return null }
    val invalidKcal = mealKcal != null && mealKcal <= 0
    val invalidProtein = mealProtein != null && mealProtein <= 0
    if (invalidKcal || invalidProtein) return null
    return MealPlanNumbers(kcal = mealKcal, protein = mealProtein, carbs = args.int("target_carbs"), fat = args.int("target_fat"))
}

private fun optimizeMealWithBounds(
    args: JsonObject,
    entry: OverlayMeal,
    items: List<MealItem>,
    pins: Set<Int>,
    target: MealPlanNumbers,
    snapshot: SyncSnapshotV1,
): FitOutcome? {
    val typical = typicalGramsMap(snapshot)
    val ranges =
        items.mapIndexed { i, item ->
            if (i in pins) {
                PortionRange(item, item.grams, item.grams, 1.0, explicit = true)
            } else {
                PortionRange.realisticDefault(item, typical[item.foodKey])
            }
        }
    val goal =
        PortionGoal(
            target = target,
            minFiber = args.dbl("min_fiber"),
            maxKcal = args.int("max_kcal"),
            minProtein = args.int("min_protein"),
            maxCarbs = args.int("max_carbs"),
            maxFat = args.int("max_fat"),
            minKcal = args.int("min_kcal"),
            maxFiber = args.dbl("max_fiber"),
        )
    val option = goal.optimize(ranges, preferMinimalChange = true)
    val missesTarget = option.unmet.isNotEmpty() || (!target.isEmpty && option.drift > 1.0)
    if (args.bool("preview") != true && missesTarget) return null
    return FitOutcome(buildDraft(entry, option.foods), ranges, option.clamped, option.unmet, option.drift <= 1.0)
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
