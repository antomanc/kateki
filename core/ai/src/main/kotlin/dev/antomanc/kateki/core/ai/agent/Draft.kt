package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.llm.WireJson
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** The model's answer as it came, before grounding: refs still unresolved, values unchecked. */
internal data class Draft(
    val title: String,
    val items: List<DraftItem>,
    val question: String,
    val options: List<DraftOption>,
)

internal data class DraftItem(
    val name: String,
    val ref: String,
    val search: String,
    val brand: String,
    val weightState: WeightState,
    val grams: Double,
    val per100g: Nutrients,
    val isAddedFat: Boolean,
)

internal data class DraftOption(
    val label: String,
    val isCurrent: Boolean,
    val itemIndex: Int,
    val item: DraftItem,
)

/**
 * Reads the answer leniently: providers without schema support may wrap the JSON in prose or a
 * code fence, so the outermost object is taken; missing fields fall back to neutral values.
 */
internal object DraftParser {
    fun parse(text: String): Draft? {
        val root = outermostObject(text) ?: return null
        val clarification = root["clarification"] as? JsonObject
        return Draft(
            title = root.text("meal_title"),
            items = (root["items"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::item) },
            question = clarification?.text("question").orEmpty(),
            options = (clarification?.get("options") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::option) },
        )
    }

    private fun item(json: JsonObject): DraftItem? {
        val name = json.text("name")
        if (name.isBlank()) return null
        return DraftItem(
            name = name,
            ref = json.text("ref"),
            search = json.text("search").ifBlank { name },
            brand = json.text("brand"),
            weightState = json.text("weight_state").toWeightState(),
            grams = json.number("grams").coerceIn(0.0, MAX_GRAMS),
            per100g = nutrients(json["per_100g"] as? JsonObject),
            isAddedFat = (json["is_added_fat"] as? JsonPrimitive)?.booleanOrNull ?: false,
        )
    }

    private fun option(json: JsonObject): DraftOption? {
        val item = item(json) ?: return null
        return DraftOption(
            label = json.text("label").ifBlank { item.name },
            isCurrent = (json["is_current"] as? JsonPrimitive)?.booleanOrNull ?: false,
            itemIndex = (json["item_index"] as? JsonPrimitive)?.intOrNull ?: -1,
            item = item,
        )
    }

    private fun nutrients(json: JsonObject?): Nutrients =
        Nutrients(
            kcal = json?.number("kcal") ?: 0.0,
            protein = json?.number("protein") ?: 0.0,
            carbs = json?.number("carbs") ?: 0.0,
            fat = json?.number("fat") ?: 0.0,
        )

    private fun String.toWeightState(): WeightState =
        WeightState.entries.firstOrNull { it.name == trim().uppercase() } ?: WeightState.AS_SERVED

    /** A single dish never weighs more than this; anything above is a unit mistake. */
    private const val MAX_GRAMS = 3_000.0
}

/** Reads the second call's answer into the 0-based candidate index chosen for each item (-1 for none). */
internal object MatchParser {
    fun parse(text: String): Map<Int, Int> {
        val root = outermostObject(text) ?: return emptyMap()
        return (root["matches"] as? JsonArray)
            .orEmpty()
            .mapNotNull { element ->
                val match = element as? JsonObject ?: return@mapNotNull null
                val index = (match["index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                val choice = (match["choice"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                index to choice
            }.toMap()
    }
}

/** The outermost JSON object in [text], which may come wrapped in prose or a code fence. */
private fun outermostObject(text: String): JsonObject? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return try {
        WireJson.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun JsonObject.text(key: String): String = ((this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content).orEmpty().trim()

private fun JsonObject.number(key: String): Double = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.0

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
