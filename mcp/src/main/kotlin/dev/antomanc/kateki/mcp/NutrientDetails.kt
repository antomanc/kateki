package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientIntake
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.math.roundToLong

private const val TWO_DECIMALS = 100.0
private const val THREE_DECIMALS = 1000.0
private const val TRACE_THRESHOLD = 0.01

/**
 * Rounds floating-point numbers in MCP responses to at most 2 decimals (3 for tiny trace amounts
 * below 0.01) so agents never see IEEE-754 noise like `28.444999999999997`. Exact integers pass through.
 */
internal fun compactJsonFloats(element: JsonElement): JsonElement =
    when (element) {
        is JsonObject -> JsonObject(element.mapValues { (_, v) -> compactJsonFloats(v) })
        is JsonArray -> JsonArray(element.map(::compactJsonFloats))
        is JsonPrimitive -> compactPrimitive(element)
    }

private fun compactPrimitive(primitive: JsonPrimitive): JsonPrimitive {
    if (primitive.isString || primitive is JsonNull || primitive.longOrNull != null) return primitive
    val value = primitive.doubleOrNull?.takeIf(Double::isFinite) ?: return primitive
    if (value == 0.0) return JsonPrimitive(0.0)
    val scale = if (abs(value) < TRACE_THRESHOLD) THREE_DECIMALS else TWO_DECIMALS
    val rounded = (value * scale).roundToLong() / scale
    return JsonPrimitive(if (rounded == 0.0) 0.0 else rounded)
}

internal fun JsonObject.nutrientSelection(): List<Nutrient> = parseNutrientSelection(default = listOf(Nutrient.FIBER))

internal fun JsonObject.nutrientSelectionOrEmpty(): List<Nutrient> = parseNutrientSelection(default = emptyList())

private fun JsonObject.parseNutrientSelection(default: List<Nutrient>): List<Nutrient> {
    val raw = this["nutrients"] ?: return default
    if (raw !is JsonArray) throw WriteConflict("INVALID_REQUEST", "Use a list of nutrient IDs or [\"all\"].")
    if (raw == JsonArray(listOf(JsonPrimitive("all")))) return Nutrient.entries
    return raw
        .map {
            (it as? JsonPrimitive)?.content?.let(Nutrient::fromKey)
                ?: throw WriteConflict("INVALID_REQUEST", "Unknown nutrient. See get_context with nutrient_catalog.")
        }.distinct()
}

internal fun nutrientDetails(items: List<MealItem>, selected: List<Nutrient>): JsonObject {
    val intake = NutrientIntake.of(items)
    return buildJsonObject {
        for (nutrient in selected) {
            val known = items.count { it.micronutrientsPer100g[nutrient] != null }
            putJsonObject(nutrient.key) {
                put("amount", intake[nutrient]?.let(::JsonPrimitive) ?: JsonNull)
                put("unit", nutrient.unit.name.lowercase())
                put("knownItems", known)
                put("totalItems", items.size)
                put("complete", known > 0 && known == items.size)
                put("energyCoverage", intake.coverage(nutrient))
            }
        }
    }
}

internal fun nutrientCatalog() =
    buildJsonObject {
        Nutrient.entries.forEach { put(it.key, it.unit.name.lowercase()) }
    }
