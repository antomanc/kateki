package dev.antomanc.kateki.core.ai.agent

import kotlinx.serialization.json.JsonArray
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

/** The first call's answer (SPEC §5.1): the meal read into items, in the order the model should think. */
internal object PlanSchema {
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
            "search" to Schema.string("English database query: plain food first, then qualifiers."),
            "brand" to Schema.string("Brand and product when a packaged product is named, else empty."),
            "ref" to Schema.string("The ref of a personal food or current item it is, else empty."),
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
            "item_index" to Schema.integer("Index to replace, or items.size for optional added fat absent from the estimate."),
            "name" to Schema.string(),
            "search" to Schema.string(),
            "ref" to Schema.string(),
            "weight_state" to weightState,
            "grams" to Schema.number(),
            "is_added_fat" to Schema.boolean("True for added fat, including the no-fat alternative."),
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

/** The second call's answer: one candidate index per item, or -1 when none is the same food. */
internal object MatchSchema {
    val schema: JsonObject =
        Schema.obj(
            "matches" to
                Schema.array(
                    Schema.obj(
                        "index" to Schema.integer(),
                        "choice" to Schema.integer("0-based index of the chosen candidate, or -1 when none is the same food."),
                    ),
                ),
        )
}

/** The planner's first call: the meal planned into items, then a short note on the choices. */
internal object MealPlanSchema {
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
            "search" to Schema.string("English database query: plain food first, then qualifiers."),
            "brand" to Schema.string("Brand and product of a packaged product, else empty."),
            "ref" to Schema.string("The ref of a personal food, scanned product or current item it is, else empty."),
            "weight_state" to Schema.enum(listOf("RAW", "COOKED", "AS_SERVED")),
            "grams" to Schema.number("Grams to use, in weight_state."),
            "per_100g" to per100g,
            "is_added_fat" to Schema.boolean("Oils, butter, dressings and sauces."),
        )

    val schema: JsonObject =
        Schema.obj(
            "meal_title" to Schema.string(),
            "items" to Schema.array(item),
            "note" to Schema.string("One or two short sentences on the dosing, exclusions or substitutions."),
        )
}

/** The planner's third call: new grams for the items that move, by index, and the note. */
internal object RecalibrateSchema {
    val schema: JsonObject =
        Schema.obj(
            "items" to
                Schema.array(
                    Schema.obj(
                        "index" to Schema.integer(),
                        "grams" to Schema.number("New grams of the item, in its weight_state."),
                    ),
                ),
            "note" to Schema.string(),
        )
}
