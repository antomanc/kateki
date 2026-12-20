package dev.antomanc.kateki.mcp

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientIntake
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal fun JsonObject.nutrientSelection(): List<Nutrient> {
    val raw = this["nutrients"] ?: return listOf(Nutrient.FIBER)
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
