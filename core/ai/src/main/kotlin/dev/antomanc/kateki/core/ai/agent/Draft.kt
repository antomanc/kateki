package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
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
    val per100g: Nutrients?,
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
 * code fence, so take the outermost object. A missing fallback can still ground in a verified row.
 */
internal object DraftParser {
    fun parse(text: String): Draft? {
        val root = outermostObject(text) ?: return null
        val clarification = root["clarification"] as? JsonObject
        return Draft(
            title = root.text("meal_title"),
            items = (root["items"] as? JsonArray).orEmpty().map { (it as? JsonObject)?.let(::item) ?: return null },
            question = clarification?.text("question").orEmpty(),
            options = (clarification?.get("options") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::option) },
        )
    }

    private fun item(json: JsonObject): DraftItem? {
        val name = json.text("name")
        val grams = (json["grams"] as? JsonPrimitive)?.doubleOrNull ?: return null
        if (name.isBlank() || !grams.isFinite() || grams < 0) return null
        val portion = grams.coerceAtMost(MAX_GRAMS)
        return DraftItem(
            name = name,
            ref = json.text("ref"),
            search = json.text("search").ifBlank { name },
            brand = json.text("brand"),
            weightState = json.text("weight_state").toWeightState(),
            grams = portion,
            per100g = nutrients(json["per_100g"] as? JsonObject)?.let { perHundred(it, portion) },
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

    private fun nutrients(json: JsonObject?): Nutrients? {
        fun value(key: String) = (json?.get(key) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
        val kcal = value("kcal")
        val protein = value("protein")
        val carbs = value("carbs")
        val fat = value("fat")
        if (kcal == null || protein == null) return null
        if (carbs == null || fat == null) return null
        return Nutrients(kcal, protein, carbs, fat)
    }

    private fun String.toWeightState(): WeightState =
        WeightState.entries.firstOrNull { it.name == trim().uppercase() } ?: WeightState.AS_SERVED

    /**
     * The model's own values, per 100 g, made usable before anything reads them. A model sometimes
     * writes the whole portion's values in per_100g: values no food holds (more kcal than pure
     * fat, more than 100 g of macros) on a portion above 100 g are scaled back to 100 g. Energy
     * still above what any food holds becomes the macros' Atwater energy.
     */
    fun perHundred(
        values: Nutrients,
        grams: Double,
    ): Nutrients {
        val impossible = values.kcal > MAX_KCAL_PER_100G || values.protein + values.carbs + values.fat > AtwaterValidator.MAX_MACRO_GRAMS
        val scaled = if (impossible && grams > HUNDRED) values * (HUNDRED / grams) else values
        if (scaled.kcal <= MAX_KCAL_PER_100G) return scaled
        return scaled.copy(kcal = AtwaterValidator.expectedKcal(scaled.protein, scaled.carbs, scaled.fat))
    }

    /** A single dish never weighs more than this; anything above is a unit mistake. */
    private const val MAX_GRAMS = 3_000.0

    /** Pure fat is about 900 kcal per 100 g; tables list fats up to 902, so leave some room. */
    private const val MAX_KCAL_PER_100G = 950.0
    private const val HUNDRED = 100.0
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
internal fun outermostObject(text: String): JsonObject? {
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

internal fun JsonObject.text(key: String): String = ((this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content).orEmpty().trim()

internal fun JsonObject.number(key: String): Double = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: 0.0

internal fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
