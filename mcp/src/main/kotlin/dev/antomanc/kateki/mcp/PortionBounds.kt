package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.PortionOption
import dev.antomanc.kateki.core.model.PortionRange
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.sync.OverlayMeal
import dev.antomanc.kateki.core.sync.SyncFingerprint
import dev.antomanc.kateki.core.sync.SyncMealDraft
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.toDomain
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.dbl
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.macroJson
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs

internal fun typicalGramsMap(snapshot: SyncSnapshotV1): Map<String, Double> =
    buildMap {
        snapshot.habits().forEach { obj ->
            val key = obj.str("foodKey")
            val grams = obj.dbl("typicalGrams")
            if (key != null && grams != null) put(key, grams)
        }
        snapshot.foodMemory.forEach { put(it.canonicalKey, it.typicalGrams) }
    }

internal fun rangeWithOverrides(
    item: MealItem,
    typicalGrams: Double?,
    min: Double?,
    max: Double?,
    step: Double?,
): PortionRange {
    val defaults = PortionRange.realisticDefault(item, typicalGrams)
    if (min == null && max == null && step == null) return defaults
    val chosenMin = min ?: minOf(defaults.min, max ?: defaults.max)
    val chosenMax = max ?: maxOf(defaults.max, chosenMin)
    val chosenStep = step ?: defaults.step
    return try {
        PortionRange(item, chosenMin, chosenMax, chosenStep, explicit = true)
    } catch (_: IllegalArgumentException) {
        invalid("No permitted portion between the supplied bounds for '${item.name}'.")
    }
}

internal fun boundsJson(range: PortionRange): JsonObject =
    buildJsonObject {
        put("min", range.min)
        put("max", range.max)
        put("step", range.step)
        put("source", if (range.explicit) "explicit" else "default")
    }

internal fun dayTotalsJson(
    totals: RoundedNutrients,
    items: List<MealItem>,
    selected: List<dev.antomanc.kateki.core.model.Nutrient>,
): JsonObject =
    buildJsonObject {
        macroJson(totals).forEach { (k, v) -> put(k, v) }
        if (selected.isNotEmpty()) put("nutrients", nutrientDetails(items, selected))
    }

internal fun mealDiffsJson(
    adjustableMeals: List<OverlayMeal>,
    slots: List<ItemSlot>,
    option: PortionOption,
    draftByEntry: Map<OverlayMeal, SyncMealDraft>,
): JsonArray {
    val grouped = slots.withIndex().groupBy { it.value.mealIndex }
    return buildJsonArray {
        adjustableMeals.forEachIndexed { mealIdx, entry ->
            val changedSlots =
                grouped[mealIdx].orEmpty().filter { (slotIdx, slot) ->
                    abs(option.foods[slotIdx].grams - entry.meal.items[slot.itemIndex].grams) > 1e-6 ||
                        slotIdx in option.clamped
                }
            if (changedSlots.isEmpty()) return@forEachIndexed
            add(singleMealDiffJson(entry, draftByEntry[entry], changedSlots, option))
        }
    }
}

private fun singleMealDiffJson(
    entry: OverlayMeal,
    draft: SyncMealDraft?,
    changedSlots: List<IndexedValue<ItemSlot>>,
    option: PortionOption,
): JsonObject {
    val updatedMeal = draft?.toDomain(entry.meal.id) ?: entry.meal
    return buildJsonObject {
        entry.mealId?.let { put("mealId", it) }
        entry.commandId?.let { put("commandId", it) }
        put("title", entry.meal.title)
        put("time", entry.meal.time.toString())
        put("fingerprint", draft?.let(SyncFingerprint::of) ?: entry.fingerprint)
        put("beforeTotals", macroJson(entry.meal.totals))
        put("afterTotals", macroJson(updatedMeal.totals))
        putJsonArray("changes") {
            changedSlots.forEach { (slotIdx, slot) ->
                val before = entry.meal.items[slot.itemIndex].grams
                val after = option.foods[slotIdx].grams
                add(
                    buildJsonObject {
                        put("index", slot.itemIndex)
                        put("name", option.foods[slotIdx].name)
                        put("originalGrams", before)
                        put("grams", after)
                        put("deltaGrams", after - before)
                        option.clamped[slotIdx]?.let { bound ->
                            put("clamped", bound)
                            put("bounds", boundsJson(slot.range))
                        }
                    },
                )
            }
        }
    }
}

internal fun optimizeDaySchema(): JsonObject =
    McpToolSchemas.tool(
        name = "optimize_day",
        description =
            "[WRITE — supports preview=true] Jointly adjust portions across a day's planned (or all) READY meals " +
                "to meet kcal/protein/macro/fiber constraints with minimal portion changes and realistic default bounds. " +
                "Pass preview=true to inspect per-meal diffs and before/after day totals; omit preview to apply atomically " +
                "(reversible with undo).",
        properties = optimizeDayProperties(),
    )

private fun optimizeDayProperties(): JsonObject =
    buildJsonObject {
        putJsonObject("date") {
            put("type", "string")
            put("description", "ISO date YYYY-MM-DD (defaults to today; up to today + 7).")
        }
        putJsonObject("scope") {
            put("type", "string")
            put("description", "'planned' (default today: meals after local time) or 'all' (all READY meals on date).")
            putJsonArray("enum") {
                add(JsonPrimitive("planned"))
                add(JsonPrimitive("all"))
            }
        }
        listOf(
            "target_kcal",
            "min_kcal",
            "max_kcal",
            "target_protein",
            "min_protein",
            "target_carbs",
            "max_carbs",
            "target_fat",
            "max_fat",
        ).forEach { putJsonObject(it) { put("type", "integer") } }
        putJsonObject("min_fiber") { put("type", "number") }
        putJsonObject("max_fiber") { put("type", "number") }
        putJsonObject("pinned_meals") {
            put("type", "array")
            put("description", "meal_id or command_id strings to leave untouched.")
            putJsonObject("items") { put("type", "string") }
        }
        put("pinned_items", pinnedItemsSchema())
        put("bounds", itemBoundsSchema())
        putJsonObject("idempotency_key") { put("type", "string") }
    }

private fun pinnedItemsSchema(): JsonObject =
    buildJsonObject {
        put("type", "array")
        put("description", "Objects with {meal_id|command_id, index} or {food_key} to pin.")
        putJsonObject("items") {
            put("type", "object")
            putJsonObject("properties") {
                listOf("meal_id", "command_id", "food_key").forEach { putJsonObject(it) { put("type", "string") } }
                putJsonObject("index") { put("type", "integer") }
            }
        }
    }

private fun itemBoundsSchema(): JsonObject =
    buildJsonObject {
        put("type", "array")
        put("description", "Optional per-item overrides: {meal_id|command_id, index, min_grams?, max_grams?, step_grams?}.")
        putJsonObject("items") {
            put("type", "object")
            putJsonObject("properties") {
                listOf("meal_id", "command_id").forEach { putJsonObject(it) { put("type", "string") } }
                putJsonObject("index") { put("type", "integer") }
                listOf("min_grams", "max_grams", "step_grams").forEach { putJsonObject(it) { put("type", "number") } }
            }
        }
    }
