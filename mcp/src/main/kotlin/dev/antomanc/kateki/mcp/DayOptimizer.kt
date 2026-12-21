package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PortionGoal
import dev.antomanc.kateki.core.model.PortionOption
import dev.antomanc.kateki.core.model.PortionRange
import dev.antomanc.kateki.core.model.optimize
import dev.antomanc.kateki.core.model.remaining
import dev.antomanc.kateki.core.sync.MAX_BATCH_CHANGES
import dev.antomanc.kateki.core.sync.OverlayDayView
import dev.antomanc.kateki.core.sync.OverlayMeal
import dev.antomanc.kateki.core.sync.SyncCommand
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncMealTarget
import dev.antomanc.kateki.core.sync.SyncOverlayState
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.core.sync.asDraft
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.core.sync.toSyncItem
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.int
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.macroJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.abs

internal data class ItemSlot(
    val mealIndex: Int,
    val itemIndex: Int,
    val range: PortionRange,
)

private data class ItemPin(val mealRef: String?, val index: Int?, val foodKey: String?)

private data class ItemBoundOverride(
    val mealRef: String,
    val index: Int,
    val min: Double?,
    val max: Double?,
    val step: Double?,
)

internal class DayOptimizer(private val store: StateStore, private val clock: Clock) {
    suspend fun execute(args: JsonObject): ToolCallResult {
        val state = store.currentOverlay() ?: return McpToolExecutor.noSnapshotError()
        val now = LocalDateTime.now(clock.withZone(state.zoneId))
        val today = now.toLocalDate()
        val date = parseTargetDate(args, today)
        val scope = parseScope(args, date == today)
        val goal = parseGoal(args)
        val preview = args.bool("preview") == true
        val day = state.dayView(date, today)
        val (adjustableMeals, fixedMeals) = partitionDayMeals(day, args, scope, now)
        val slots = buildSlots(adjustableMeals, parsePinnedItems(args), parseBounds(args), typicalGramsMap(state.snapshot))
        if (slots.none { !it.range.isPinned }) invalid("All items in scope are pinned.")
        val option = goal.optimize(slots.map { it.range }, fixedItems = fixedMeals.flatMap { it.meal.items }, preferMinimalChange = true)
        val updatedDrafts = buildUpdatedDrafts(adjustableMeals, slots, option, today)
        val outcome = applyIfNeeded(args, state, updatedDrafts, preview)
        return formatResponse(day, date, scope, adjustableMeals, slots, option, updatedDrafts, outcome, args.nutrientSelection())
    }

    private fun parseTargetDate(args: JsonObject, today: LocalDate): LocalDate {
        val date = args.str("date")?.let(::parseDay) ?: today
        if (date > today.plusDays(SyncValidation.MAX_FUTURE_DAYS)) invalid("Date cannot be more than 7 days in the future.")
        return date
    }

    private fun partitionDayMeals(
        day: OverlayDayView,
        args: JsonObject,
        scope: String,
        now: LocalDateTime,
    ): Pair<List<OverlayMeal>, List<OverlayMeal>> {
        val readyMeals = day.meals.filter { it.meal.status == MealStatus.READY }
        if (readyMeals.isEmpty()) invalid("No READY meals on ${day.date} to optimize.")
        val pinnedMeals = parsePinnedMeals(args)
        val partitioned =
            readyMeals.partition { entry ->
                val inScope = scope == "all" || entry.date.atTime(entry.meal.time) > now
                inScope && !(entry.mealId in pinnedMeals || entry.commandId in pinnedMeals)
            }
        if (partitioned.first.isEmpty()) invalid("No adjustable READY meals in scope '$scope' on ${day.date}.")
        return partitioned
    }

    private suspend fun applyIfNeeded(
        args: JsonObject,
        state: SyncOverlayState,
        updatedDrafts: List<Pair<OverlayMeal, SyncMealDraft>>,
        preview: Boolean,
    ): EnqueueOutcome? {
        if (preview) return null
        if (updatedDrafts.isEmpty()) invalid("Current portions already satisfy constraints; no changes to apply.")
        if (updatedDrafts.size > MAX_BATCH_CHANGES) {
            invalid("Too many changed meals (${updatedDrafts.size}); pin some meals or stay within $MAX_BATCH_CHANGES.")
        }
        val commands = updatedDrafts.map { (entry, draft) -> toReplaceCommand(entry, draft, state) }
        val key = args.str("idempotency_key")
        val batch =
            if (commands.size == 1) {
                commands.single().copy(idempotencyKey = key)
            } else {
                SyncCommand.MealBatch(
                    UUID.randomUUID().toString(),
                    state.snapshot.syncEpoch,
                    clock.instant().toString(),
                    key,
                    commands,
                )
            }
        return store.enqueue(batch, intent("optimize_day", args), preview = false)
    }

    private fun toReplaceCommand(
        entry: OverlayMeal,
        draft: SyncMealDraft,
        state: SyncOverlayState,
    ): SyncCommand.ReplaceMeal {
        val target =
            entry.commandId?.let { SyncMealTarget.PendingCommand(it, entry.fingerprint) }
                ?: SyncMealTarget.SyncedMeal(requireNotNull(entry.mealId), entry.date.toString(), entry.fingerprint)
        return SyncCommand.ReplaceMeal(
            commandId = UUID.randomUUID().toString(),
            syncEpoch = state.snapshot.syncEpoch,
            createdAt = clock.instant().toString(),
            target = target,
            replacement = draft,
            original = entry.meal.asDraft(entry.date),
        )
    }

    private fun formatResponse(
        day: OverlayDayView,
        date: LocalDate,
        scope: String,
        adjustableMeals: List<OverlayMeal>,
        slots: List<ItemSlot>,
        option: PortionOption,
        updatedDrafts: List<Pair<OverlayMeal, SyncMealDraft>>,
        outcome: EnqueueOutcome?,
        selected: List<dev.antomanc.kateki.core.model.Nutrient>,
    ): ToolCallResult {
        val draftByEntry = updatedDrafts.toMap()
        val afterMeals = day.meals.map { entry -> draftByEntry[entry]?.toDomain(entry.meal.id) ?: entry.meal }
        val afterSummary = NutritionCalculator.summary(afterMeals, day.targets.targets)
        return ToolCallResult(
            buildJsonObject {
                put("simulationMode", store.simulationMode)
                put("date", date.toString())
                put("scope", scope)
                put("preview", outcome == null)
                outcome?.let {
                    put("commandId", it.command.commandId)
                    put("deduplicated", it.deduplicated)
                    it.cancelledPendingCommandId?.let { id ->
                        put("updatedPendingCommandId", id)
                        put("status", "APPLIED_IN_INBOX")
                    }
                }
                put("meetsConstraints", option.unmet.isEmpty())
                putJsonArray("unmet") { option.unmet.forEach { add(JsonPrimitive(it)) } }
                put("withinTolerance", option.drift <= 1.0)
                put("clamped", option.clamped.isNotEmpty())
                put("before", dayTotalsJson(day.summary.consumed, day.meals.flatMap { it.meal.items }, selected))
                put("after", dayTotalsJson(afterSummary.consumed, afterMeals.flatMap { it.items }, selected))
                put("remaining", macroJson(afterSummary.remaining))
                put("meals", mealDiffsJson(adjustableMeals, slots, option, draftByEntry))
            },
        )
    }
}

private fun parseScope(args: JsonObject, isToday: Boolean): String {
    val raw = args.str("scope")?.lowercase() ?: return if (isToday) "planned" else "all"
    if (raw != "planned" && raw != "all") invalid("scope must be 'planned' or 'all'.")
    return raw
}

private fun parseGoal(args: JsonObject): PortionGoal {
    val target =
        MealPlanNumbers(
            kcal = args.int("target_kcal"),
            protein = args.int("target_protein"),
            carbs = args.int("target_carbs"),
            fat = args.int("target_fat"),
        )
    val minKcal = args.int("min_kcal")
    val maxKcal = args.int("max_kcal")
    val minProtein = args.int("min_protein")
    val maxCarbs = args.int("max_carbs")
    val maxFat = args.int("max_fat")
    val minFiber = args.dbl("min_fiber")
    val maxFiber = args.dbl("max_fiber")
    if (minKcal != null && maxKcal != null && minKcal > maxKcal) invalid("min_kcal cannot exceed max_kcal.")
    if (minFiber != null && maxFiber != null && minFiber > maxFiber) invalid("min_fiber cannot exceed max_fiber.")
    val hasAny = !target.isEmpty || listOf(minKcal, maxKcal, minProtein, maxCarbs, maxFat, minFiber, maxFiber).any { it != null }
    if (!hasAny) invalid("Provide at least one target or constraint (e.g. min_kcal, max_kcal, min_protein, max_fiber).")
    return PortionGoal(target, minFiber, maxKcal, minProtein, maxCarbs, maxFat, minKcal, maxFiber)
}

private fun parsePinnedMeals(args: JsonObject): Set<String> {
    val raw = args["pinned_meals"] ?: return emptySet()
    if (raw !is JsonArray) invalid("pinned_meals must be an array of meal_id or command_id strings.")
    return raw.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: invalid("Invalid pinned_meals entry.") }.toSet()
}

private fun parsePinnedItems(args: JsonObject): List<ItemPin> {
    val raw = args["pinned_items"] ?: return emptyList()
    if (raw !is JsonArray) invalid("pinned_items must be an array.")
    return raw.map { elem ->
        val obj = elem as? JsonObject ?: invalid("Each pinned_items entry must be an object.")
        val mealRef = obj.str("meal_id") ?: obj.str("command_id")
        val index = obj.int("index")
        val foodKey = obj.str("food_key")
        if (foodKey == null && (mealRef == null || index == null)) {
            invalid("Each pinned_items entry requires food_key or (meal_id/command_id + index).")
        }
        ItemPin(mealRef, index, foodKey)
    }
}

private fun parseBounds(args: JsonObject): List<ItemBoundOverride> {
    val raw = args["bounds"] ?: return emptyList()
    if (raw !is JsonArray) invalid("bounds must be an array.")
    return raw.map { elem ->
        val obj = elem as? JsonObject ?: invalid("Each bounds entry must be an object.")
        val mealRef = obj.str("meal_id") ?: obj.str("command_id") ?: invalid("bounds entry requires meal_id or command_id.")
        val index = obj.int("index") ?: invalid("bounds entry requires index.")
        ItemBoundOverride(mealRef, index, obj.dbl("min_grams"), obj.dbl("max_grams"), obj.dbl("step_grams"))
    }
}

private fun buildSlots(
    meals: List<OverlayMeal>,
    pins: List<ItemPin>,
    overrides: List<ItemBoundOverride>,
    typical: Map<String, Double>,
): List<ItemSlot> =
    buildList {
        meals.forEachIndexed { mealIdx, entry ->
            entry.meal.items.forEachIndexed { itemIdx, item ->
                val pinned =
                    pins.any { pin ->
                        (pin.foodKey != null && pin.foodKey == item.foodKey) ||
                            (pin.mealRef != null && (entry.mealId == pin.mealRef || entry.commandId == pin.mealRef) && pin.index == itemIdx)
                    }
                val override =
                    overrides.firstOrNull {
                        (entry.mealId == it.mealRef || entry.commandId == it.mealRef) && it.index == itemIdx
                    }
                val range =
                    if (pinned) {
                        PortionRange(item, item.grams, item.grams, 1.0, explicit = true)
                    } else {
                        rangeWithOverrides(item, typical[item.foodKey], override?.min, override?.max, override?.step)
                    }
                add(ItemSlot(mealIdx, itemIdx, range))
            }
        }
    }

private fun buildUpdatedDrafts(
    meals: List<OverlayMeal>,
    slots: List<ItemSlot>,
    option: PortionOption,
    today: LocalDate,
): List<Pair<OverlayMeal, SyncMealDraft>> {
    val grouped = slots.withIndex().groupBy { it.value.mealIndex }
    return buildList {
        meals.forEachIndexed { mealIdx, entry ->
            val mealSlots = grouped[mealIdx].orEmpty()
            val newItems = mealSlots.map { (slotIdx, _) -> option.foods[slotIdx] }
            val changed = newItems.indices.any { abs(newItems[it].grams - entry.meal.items[it].grams) > 1e-6 }
            if (!changed) return@forEachIndexed
            val draft =
                SyncMealDraft(
                    date = entry.date.toString(),
                    time = entry.meal.time.toString(),
                    title = entry.meal.title,
                    groupId = entry.meal.groupId,
                    items = newItems.map { it.toSyncItem() },
                )
            when (val valid = SyncValidation.validateDraft(draft, today)) {
                is SyncValidationResult.Invalid -> invalid(valid.reason)
                is SyncValidationResult.Valid -> add(entry to valid.value)
            }
        }
    }
}
