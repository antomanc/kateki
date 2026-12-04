package dev.antomanc.kateki.core.ai.agent

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A tiny JSON-schema builder for the subset all three providers accept in strict mode: closed
 * objects whose properties are all required, no nullable types (an empty string or list stands
 * for "none"), no numeric bounds.
 */
internal object Schema {
    fun obj(vararg properties: Pair<String, JsonObject>): JsonObject =
        buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(properties.toMap()))
            put("required", JsonArray(properties.map { JsonPrimitive(it.first) }))
            put("additionalProperties", false)
        }

    fun array(items: JsonObject): JsonObject =
        buildJsonObject {
            put("type", "array")
            put("items", items)
        }

    fun string(description: String? = null): JsonObject = typed("string", description)

    fun number(description: String? = null): JsonObject = typed("number", description)

    fun integer(description: String? = null): JsonObject = typed("integer", description)

    fun boolean(description: String? = null): JsonObject = typed("boolean", description)

    fun enum(
        values: List<String>,
        description: String? = null,
    ): JsonObject =
        buildJsonObject {
            put("type", "string")
            put("enum", JsonArray(values.map(::JsonPrimitive)))
            description?.let { put("description", it) }
        }

    private fun typed(
        type: String,
        description: String?,
    ): JsonObject =
        buildJsonObject {
            put("type", type)
            description?.let { put("description", it) }
        }
}

/** The answer the engine asks for (SPEC §5.1, Turn 2), in the order the model should think. */
internal object MealSchema {
    private val weightState = Schema.enum(listOf("RAW", "COOKED", "AS_SERVED"))

    private val per100g =
        Schema.obj(
            "kcal" to Schema.number(),
            "protein" to Schema.number(),
            "carbs" to Schema.number(),
            "fat" to Schema.number(),
        )

    private val item =
        Schema.obj(
            "name" to Schema.string("Short display name in the user's language."),
            "ref" to Schema.string("The ref of the chosen candidate, or empty when none fits."),
            "weight_state" to weightState,
            "portion_reasoning" to Schema.string("One short sentence on how the grams were judged."),
            "grams" to Schema.number("Grams of the item in weight_state."),
            "per_100g" to per100g,
            "is_added_fat" to Schema.boolean("Oils, butter, dressings and sauces added to the dish."),
        )

    private val option =
        Schema.obj(
            "label" to Schema.string("One or two words."),
            "is_current" to Schema.boolean("True for the option the items already describe."),
            "item_index" to Schema.integer("Index in items of the item this option replaces."),
            "name" to Schema.string(),
            "ref" to Schema.string(),
            "weight_state" to weightState,
            "grams" to Schema.number(),
            "per_100g" to per100g,
        )

    val schema: JsonObject =
        Schema.obj(
            "meal_title" to Schema.string(),
            "items" to Schema.array(item),
            "clarification" to
                Schema.obj(
                    "question" to Schema.string("Empty when there is nothing worth asking."),
                    "options" to Schema.array(option),
                ),
        )
}

internal fun JsonElement?.asStringList(): List<String> =
    (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.trim() }.orEmpty()
