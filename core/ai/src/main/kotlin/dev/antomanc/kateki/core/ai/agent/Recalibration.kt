package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.model.MealPlanNumbers
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.PlannedIngredient
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.fitPortions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/** A plan's items with the note that explains them. */
internal data class NotedPlan(
    val items: List<PlannedIngredient>,
    val note: String,
)

/**
 * The planner's optional third call. The first call doses against its own estimates; once the
 * items are grounded, the verified values can move the totals off the target. When a number was
 * asked for, the totals miss it, and some item is free to move, the fast model gets every item's
 * verified values and returns new grams. Kotlin applies them to the grounded items alone (values
 * and pins never change) and keeps the result only when it lands closer.
 */
internal class Recalibration(
    private val client: LlmClient,
) {
    suspend fun apply(
        plan: NotedPlan,
        target: MealPlanNumbers,
    ): NotedPlan {
        val before = totals(plan.items)
        if (target.isEmpty || target.isMetBy(before) || plan.items.none { !it.pinned }) return plan
        // For coupled targets, prefer a bounded joint fit to another round trip. Only take an
        // actual hit; an infeasible target still gets the existing conversational fallback.
        if (target.protein != null || target.carbs != null || target.fat != null) {
            val fit = MealPlanProposal("", plan.items, "").fitPortions(target)
            if (fit != null && target.isMetBy(fit.totals)) return NotedPlan(fit.items, "")
        }
        val request =
            LlmRequest(
                system = Prompts.recalibrate(),
                conversation = listOf(LlmMessage.User(input(plan, target, before))),
                outputSchema = RecalibrateSchema.schema,
                effort = Effort.LOW,
            )
        val answer = answer(request) ?: return plan
        val adjusted = adjusted(plan.items, answer)
        return if (target.drift(totals(adjusted)) >= target.drift(before)) {
            plan
        } else {
            NotedPlan(adjusted, answer.text("note").ifBlank { plan.note })
        }
    }

    /** Fine-tuning is optional: a call that fails leaves the grounded plan as it was. */
    private suspend fun answer(request: LlmRequest): JsonObject? =
        try {
            outermostObject(complete(client, request).text)
        } catch (_: EstimationException) {
            null
        }

    private fun input(
        plan: NotedPlan,
        target: MealPlanNumbers,
        totals: RoundedNutrients,
    ): String =
        buildJsonObject {
            put(
                "target",
                buildJsonObject {
                    target.kcal?.let { put("kcal", it) }
                    target.protein?.let { put("protein", it) }
                    target.carbs?.let { put("carbs", it) }
                    target.fat?.let { put("fat", it) }
                },
            )
            put(
                "totals_now",
                buildJsonObject {
                    put("kcal", totals.kcal)
                    put("protein", totals.protein)
                    put("carbs", totals.carbs)
                    put("fat", totals.fat)
                },
            )
            put(
                "items",
                buildJsonArray {
                    plan.items.forEachIndexed { index, planned ->
                        add(
                            buildJsonObject {
                                put("index", index)
                                put("name", planned.item.name)
                                put("weight_state", planned.item.weightState.name)
                                put("grams", planned.item.grams.roundToInt())
                                put("per_100g", planned.item.per100g.toJson())
                                put("pinned", planned.pinned)
                            },
                        )
                    }
                },
            )
            put("note", plan.note)
        }.toString()

    /** New grams where the answer gives usable ones for an item free to move; everything else as it was. */
    private fun adjusted(
        items: List<PlannedIngredient>,
        answer: JsonObject,
    ): List<PlannedIngredient> {
        val grams =
            (answer["items"] as? JsonArray)
                .orEmpty()
                .mapNotNull { element ->
                    val entry = element as? JsonObject ?: return@mapNotNull null
                    val index = (entry["index"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                    val value = (entry["grams"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_GRAMS }
                    value?.let { index to it }
                }.toMap()
        return items.mapIndexed { index, planned ->
            val next = grams[index]
            if (planned.pinned || next == null) planned else planned.copy(item = planned.item.copy(grams = next))
        }
    }

    private fun totals(items: List<PlannedIngredient>): RoundedNutrients = NutritionCalculator.mealTotals(items.map { it.item })

    private companion object {
        /** The same bound as a read: no single ingredient weighs more. */
        const val MAX_GRAMS = 3_000.0
    }
}
