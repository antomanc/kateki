package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightConversion
import dev.antomanc.kateki.core.model.WeightState
import java.util.concurrent.ConcurrentHashMap

/** A food the engine has verified values for, under the ref the model sees. */
internal data class KnownFood(
    val key: String,
    val per100g: Nutrients,
    val weightState: WeightState,
    val yieldFactor: Double?,
    val source: NutritionSource,
    val dietClass: DietClass?,
    val micronutrientsPer100g: Micronutrients = Micronutrients.UNKNOWN,
)

/**
 * Every food offered to the model during one estimate, by ref: candidates from the tools, the
 * personal foods in the prompt, and (when refining) the meal's current items. Grounding reads
 * values only from here, so a number the model copies wrong never reaches the diary.
 */
internal class FoodRegistry {
    private val foods = ConcurrentHashMap<String, KnownFood>()

    fun register(
        ref: String,
        food: KnownFood,
    ): String {
        foods[ref] = food
        return ref
    }

    operator fun get(ref: String): KnownFood? = foods[ref]

    fun dietClassOf(key: String): DietClass? = foods.values.firstOrNull { it.key == key }?.dietClass
}

/** Turns a draft into diary items: verified values for every ref, the model's estimate otherwise. */
internal class Grounder(
    private val registry: FoodRegistry,
    private val foods: FoodSearch,
    private val ids: IdSource,
) {
    suspend fun items(draft: Draft): List<MealItem> =
        draft.items.map {
            item(it)
                ?: throw EstimationException("An item has no nutrition values")
        }

    suspend fun clarification(
        draft: Draft,
        items: List<MealItem>,
    ): Clarification? {
        if (draft.question.isBlank()) return null
        val options =
            draft.options.mapNotNull { option ->
                if (option.itemIndex !in items.indices) return@mapNotNull null
                val replacement = item(option.item)
                if (replacement == null) {
                    if (option.isCurrent) return null
                    return@mapNotNull null
                }
                val replaced = items.toMutableList().apply { set(option.itemIndex, replacement) }
                val checked = AtwaterValidator.validate(replaced)
                // Without its current option the row would select and compare against another one.
                if (checked.rejected.isNotEmpty()) {
                    if (option.isCurrent) return null
                    return@mapNotNull null
                }
                ClarificationOption(label = option.label, isCurrent = option.isCurrent, items = checked.items)
            }
        return Clarification(draft.question, options)
    }

    private suspend fun item(draft: DraftItem): MealItem? {
        val known = known(draft.ref)
        val factor = known?.let { WeightConversion.densityFactor(it.weightState, draft.weightState, it.yieldFactor) }
        // Never attach a rejected dry row's key to a cooked estimate: a later nutrient
        // backfill would otherwise associate the two again.
        val row =
            known?.takeUnless {
                factor == null && isIncompatibleState(it.weightState, draft.weightState, it.per100g.kcal, draft.per100g?.kcal)
            }
        val values = row?.let { it.per100g * (factor ?: 1.0) } ?: draft.per100g ?: return null
        return MealItem(
            id = ids.next(),
            foodKey = row?.key ?: estimateKey(draft.name),
            name = draft.name,
            grams = draft.grams,
            per100g = values,
            weightState = if (row != null && factor == null) row.weightState else draft.weightState,
            source = row?.source ?: NutritionSource.AI_ESTIMATE,
            micronutrientsPer100g = row?.let { it.micronutrientsPer100g * (factor ?: 1.0) } ?: Micronutrients.UNKNOWN,
            isAddedFat = draft.isAddedFat,
        )
    }

    private suspend fun known(ref: String): KnownFood? {
        if (ref.isBlank()) return null
        registry[ref]?.let { return it }
        // A database id the model knew without searching still grounds, if it exists.
        val id = ref.removePrefix(Refs.DB)
        if (!ref.startsWith(Refs.DB) || id.isBlank()) return null
        return foods.find(id)?.let { Refs.known(it) }?.also { registry.register(ref, it) }
    }

    private fun isIncompatibleState(
        knownState: WeightState,
        draftState: WeightState,
        knownKcal: Double,
        draftKcal: Double?,
    ): Boolean {
        val rawCookedSwap =
            (knownState == WeightState.RAW && draftState == WeightState.COOKED) ||
                (knownState == WeightState.COOKED && draftState == WeightState.RAW)
        if (!rawCookedSwap) return false
        if (draftKcal == null) return true
        if (knownKcal <= 0.0 || draftKcal <= 0.0) return false
        val ratio = maxOf(knownKcal, draftKcal) / minOf(knownKcal, draftKcal)
        return ratio > MAX_UNCONVERTED_KCAL_RATIO
    }

    private fun estimateKey(name: String): String = Refs.ESTIMATE + name.lowercase().replace(NON_WORD, "_").trim('_')

    private companion object {
        val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        const val MAX_UNCONVERTED_KCAL_RATIO = 1.5
    }
}
