package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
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
    suspend fun items(draft: Draft): List<MealItem> = draft.items.map { item(it) }

    suspend fun clarification(
        draft: Draft,
        items: List<MealItem>,
    ): Clarification? {
        if (draft.question.isBlank()) return null
        val options =
            draft.options.mapNotNull { option ->
                if (option.itemIndex !in items.indices) return@mapNotNull null
                val replaced = items.toMutableList().apply { set(option.itemIndex, item(option.item)) }
                val checked = AtwaterValidator.validate(replaced)
                if (checked.rejected.isNotEmpty()) return@mapNotNull null
                ClarificationOption(label = option.label, isCurrent = option.isCurrent, items = checked.items)
            }
        return Clarification(draft.question, options)
    }

    private suspend fun item(draft: DraftItem): MealItem {
        val known = known(draft.ref)
        val base =
            MealItem(
                id = ids.next(),
                foodKey = known?.key ?: estimateKey(draft.name),
                name = draft.name,
                grams = draft.grams,
                per100g = perHundred(draft),
                weightState = draft.weightState,
                source = NutritionSource.AI_ESTIMATE,
                isAddedFat = draft.isAddedFat,
            )
        if (known == null) return base
        // Values come from the verified row, restated for the state the grams are in. When a
        // RAW↔COOKED pair has no yield factor and their energy density diverges sharply (e.g. dry
        // grain matched to cooked grams), keep the model's estimate instead of applying raw kcal.
        val factor = WeightConversion.densityFactor(known.weightState, draft.weightState, known.yieldFactor)
        if (factor == null && isIncompatibleState(known.weightState, draft.weightState, known.per100g.kcal, draft.per100g.kcal)) {
            return base
        }
        return base.copy(
            per100g = known.per100g * (factor ?: 1.0),
            micronutrientsPer100g = known.micronutrientsPer100g * (factor ?: 1.0),
            weightState = if (factor != null) draft.weightState else known.weightState,
            source = known.source,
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
        draftKcal: Double,
    ): Boolean {
        val rawCookedSwap =
            (knownState == WeightState.RAW && draftState == WeightState.COOKED) ||
                (knownState == WeightState.COOKED && draftState == WeightState.RAW)
        if (!rawCookedSwap || knownKcal <= 0.0 || draftKcal <= 0.0) return false
        val ratio = maxOf(knownKcal, draftKcal) / minOf(knownKcal, draftKcal)
        return ratio > MAX_UNCONVERTED_KCAL_RATIO
    }

    /**
     * The model's own values, per 100 g. A model sometimes writes the whole portion's values in
     * per_100g; values no food holds (more kcal than pure fat, more than 100 g of macros) on a
     * portion above 100 g are read as the portion's and scaled back to 100 g.
     */
    private fun perHundred(draft: DraftItem): Nutrients {
        val n = draft.per100g
        val impossible = n.kcal > MAX_KCAL_PER_100G || n.protein + n.carbs + n.fat > AtwaterValidator.MAX_MACRO_GRAMS
        return if (impossible && draft.grams > HUNDRED) n * (HUNDRED / draft.grams) else n
    }

    private fun estimateKey(name: String): String = Refs.ESTIMATE + name.lowercase().replace(NON_WORD, "_").trim('_')

    private companion object {
        val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
        const val MAX_UNCONVERTED_KCAL_RATIO = 1.5
        const val MAX_KCAL_PER_100G = 900.0
        const val HUNDRED = 100.0
    }
}
