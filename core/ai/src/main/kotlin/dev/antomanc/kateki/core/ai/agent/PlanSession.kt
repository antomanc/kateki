package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.aim
import dev.antomanc.kateki.core.model.remaining
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** An item the planner already holds verified values for: a current item or a scanned product. */
internal data class HeldItem(
    val item: MealItem,
    val pinned: Boolean,
)

/**
 * One planning request as the model sees it. The current plan's items and the scanned products
 * are registered under their refs before the call, so the model doses against their exact values
 * and they ground with no lookup; [held] keeps them by ref to restore their pins afterwards.
 */
internal class PlanSession(
    private val request: MealPlanRequest,
    registry: FoodRegistry,
) {
    val held: Map<String, HeldItem> =
        buildMap {
            request.currentProposal?.items?.forEachIndexed { index, planned ->
                put(registry.register("${Refs.CURRENT}$index", Refs.known(planned.item)), HeldItem(planned.item, planned.pinned))
            }
            request.scannedProducts.forEachIndexed { index, product ->
                put(registry.register("${Refs.SCANNED}$index", Refs.known(product.item)), HeldItem(product.item, product.pinned))
            }
        }

    /**
     * The grounded [items] of the answer [draft] with their pins: an item the model tied to a
     * pinned one is that item exactly, grams included, and a pinned item the model left out comes
     * back unless the person excluded it. Items tied to a held one keep its id, so the UI keeps
     * track of them across refinements.
     */
    fun pinned(
        draft: List<DraftItem>,
        items: List<MealItem>,
    ): List<PlannedIngredient> {
        val used = mutableSetOf<String>()
        val planned =
            draft.zip(items).mapNotNull { (answer, item) ->
                val held = held[answer.ref]
                val first = held != null && used.add(answer.ref)
                when {
                    held == null -> PlannedIngredient(item)
                    held.pinned -> if (first) PlannedIngredient(held.item, pinned = true) else null
                    first -> PlannedIngredient(item.copy(id = held.item.id))
                    else -> PlannedIngredient(item)
                }
            }
        val excluded = request.excludedNames.map { it.trim().lowercase() }.toSet()
        val keys = planned.map { it.item.foodKey }.toMutableSet()
        val restored =
            held.values.filter {
                it.pinned && it.item.name
                    .trim()
                    .lowercase() !in excluded && keys.add(it.item.foodKey)
            }
        return planned + restored.map { PlannedIngredient(it.item, pinned = true) }
    }

    fun text(instruction: String): PlanRequestText =
        PlanRequestText(
            day = day().toString(),
            target = target().toString(),
            scanned = scanned(),
            current = current(),
            excluded = if (request.excludedNames.isEmpty()) NONE else JsonArray(request.excludedNames.map(::JsonPrimitive)).toString(),
            history = history(),
            instruction = instruction,
        )

    private fun day(): JsonObject {
        val summary = request.summary
        return buildJsonObject {
            put("targets", summary.targets.toJson())
            put("consumed", summary.consumed.toJson())
            put("remaining", summary.remaining.toJson())
            put(
                "meals_logged",
                buildJsonArray {
                    request.todayMeals.forEach { meal ->
                        add(
                            buildJsonObject {
                                put("title", meal.title)
                                macros(meal.totals)
                            },
                        )
                    }
                },
            )
        }
    }

    private fun target(): JsonObject {
        val aim = request.target.aim(request.summary)
        val mode =
            when (request.target) {
                MealPlanTarget.Free -> FREE
                MealPlanTarget.RemainingToday -> if (aim.required.isEmpty) FREE else "REMAINING_TODAY"
                is MealPlanTarget.Custom -> "CUSTOM"
            }
        val suggested =
            MealPlanNumbers(
                protein = aim.guide.protein.takeIf { aim.required.protein == null },
                carbs = aim.guide.carbs.takeIf { aim.required.carbs == null },
                fat = aim.guide.fat.takeIf { aim.required.fat == null },
            )
        return buildJsonObject {
            put("mode", mode)
            numbers(aim.required)
            if (!suggested.isEmpty) put("suggested", buildJsonObject { numbers(suggested) })
        }
    }

    private fun scanned(): String =
        lines(
            request.scannedProducts.mapIndexed { index, product ->
                buildJsonObject {
                    put("ref", "${Refs.SCANNED}$index")
                    put("name", product.item.name)
                    put("barcode", product.barcode)
                    put("weight_state", product.item.weightState.name)
                    put("per_100g", product.item.per100g.toJson())
                    put("pack_grams", product.item.grams.roundToInt())
                    put("pinned", product.pinned)
                }
            },
        )

    private fun current(): String {
        val proposal = request.currentProposal ?: return NONE
        return buildJsonObject {
            put("title", proposal.title)
            put("note", proposal.note)
            put(
                "items",
                buildJsonArray {
                    proposal.items.forEachIndexed { index, planned ->
                        val item = planned.item
                        add(
                            buildJsonObject {
                                put("ref", "${Refs.CURRENT}$index")
                                put("name", item.name)
                                put("weight_state", item.weightState.name)
                                put("grams", item.grams.roundToInt())
                                put("per_100g", item.per100g.toJson())
                                put("is_added_fat", item.isAddedFat)
                                put("pinned", planned.pinned)
                            },
                        )
                    }
                },
            )
        }.toString()
    }

    private fun history(): String =
        lines(
            request.history.takeLast(HISTORY_TURNS).map { turn ->
                buildJsonObject {
                    put("request", turn.instruction)
                    if (turn.hadPhoto) put("with_photo", true)
                    if (turn.assistantNote.isNotBlank()) put("your_note", turn.assistantNote)
                }
            },
        )

    private fun lines(entries: List<JsonObject>): String = if (entries.isEmpty()) NONE else entries.joinToString("\n")

    companion object {
        /** Refinements remember this many earlier requests. */
        const val HISTORY_TURNS = 6
        private const val NONE = "None."
        private const val FREE = "FREE"

        /** A saved meal for the system prompt: its name and rounded totals. */
        fun savedMeal(preset: Preset): JsonObject =
            buildJsonObject {
                put("saved_meal", preset.name)
                macros(preset.totals)
            }
    }
}

private fun JsonObjectBuilder.macros(values: RoundedNutrients) {
    put("kcal", values.kcal)
    put("protein", values.protein)
    put("carbs", values.carbs)
    put("fat", values.fat)
}

private fun JsonObjectBuilder.numbers(values: MealPlanNumbers) {
    values.kcal?.let { put("kcal", it) }
    values.protein?.let { put("protein", it) }
    values.carbs?.let { put("carbs", it) }
    values.fat?.let { put("fat", it) }
}

private fun RoundedNutrients.toJson(): JsonObject = buildJsonObject { macros(this@toJson) }

private fun Targets.toJson(): JsonObject = RoundedNutrients(kcal, protein, carbs, fat).toJson()
