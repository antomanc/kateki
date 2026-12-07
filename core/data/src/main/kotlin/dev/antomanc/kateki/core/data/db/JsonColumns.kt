package dev.antomanc.kateki.core.data.db

import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// JSON columns hold their own small DTOs, so a refactor of the domain model never silently
// changes what is on disk.

@Serializable
internal data class NutrientsJson(
    val kcal: Double,
    val p: Double,
    val c: Double,
    val f: Double,
)

@Serializable
internal data class ItemJson(
    val id: Long,
    val key: String,
    val name: String,
    val grams: Double,
    val per100g: NutrientsJson,
    val state: WeightState,
    val source: NutritionSource,
    val addedFat: Boolean = false,
    /** Null in rows written before nutrients existed: the backfill fills them. */
    val nutrients: Map<String, Double>? = null,
)

@Serializable
internal data class OptionJson(
    val label: String,
    val current: Boolean,
    val items: List<ItemJson>,
)

@Serializable
internal data class ClarificationJson(
    val question: String,
    val options: List<OptionJson>,
)

internal val StorageJson = Json { ignoreUnknownKeys = true }

internal fun Nutrients.toJson() = NutrientsJson(kcal, protein, carbs, fat)

internal fun NutrientsJson.toModel() = Nutrients(kcal, p, c, f)

@Serializable
internal data class MemoryValuesJson(
    val kcal: Double,
    val p: Double,
    val c: Double,
    val f: Double,
    /** Null in memories written before nutrients existed: the backfill fills them. */
    val nutrients: Map<String, Double>? = null,
)

internal fun MealItem.toJson() =
    ItemJson(id, foodKey, name, grams, per100g.toJson(), weightState, source, isAddedFat, micronutrientsPer100g.toKeyed())

internal fun ItemJson.toModel() = MealItem(id, key, name, grams, per100g.toModel(), state, source, addedFat, nutrients.toMicronutrients())

internal fun Clarification.encode(): String =
    StorageJson.encodeToString(
        ClarificationJson(question, options.map { option -> OptionJson(option.label, option.isCurrent, option.items.map { it.toJson() }) }),
    )

internal fun decodeClarification(json: String): Clarification {
    val dto = StorageJson.decodeFromString<ClarificationJson>(json)
    return Clarification(dto.question, dto.options.map { o -> ClarificationOption(o.label, o.current, o.items.map { it.toModel() }) })
}

internal fun encodeItems(items: List<MealItem>): String = StorageJson.encodeToString(items.map { it.toJson() })

internal fun decodeItems(json: String): List<MealItem> = StorageJson.decodeFromString<List<ItemJson>>(json).map { it.toModel() }
