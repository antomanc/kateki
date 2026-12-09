package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.model.MealItem
import kotlinx.serialization.json.JsonPrimitive

/**
 * The second call, shared by estimates and plans: every item (and clarification option) without
 * a ref that grounds gets candidates, and the model picks one per distinct food. A ref the model
 * did not get from a candidate list or the prompt is dropped, so the item stays the model's own
 * estimate.
 */
internal suspend fun matchDraft(
    client: LlmClient,
    plan: Draft,
    lookup: FoodLookup,
    registry: FoodRegistry,
): Draft {
    val targets = plan.items + plan.options.map { it.item }
    val open = targets.filter { registry[it.ref] == null }.distinctBy(::matchKey)
    val refs = targets.associateWith { it.ref.takeIf { ref -> registry[ref] != null }.orEmpty() }.toMutableMap()
    if (open.isNotEmpty()) {
        val candidates = lookup.candidates(open)
        if (candidates.any { it.isNotEmpty() }) {
            // Picking among a few named rows is a simple step: little reasoning, much less latency.
            val request =
                LlmRequest(
                    system = Prompts.match(),
                    conversation = listOf(LlmMessage.User(matchInput(open, candidates))),
                    outputSchema = MatchSchema.schema,
                    effort = Effort.LOW,
                )
            val chosen = MatchParser.parse(complete(client, request).text)
            val byKey =
                open.indices.associate { index ->
                    val choice = chosen[index] ?: -1
                    val ref = (candidates[index].getOrNull(choice)?.get("ref") as? JsonPrimitive)?.content.orEmpty()
                    matchKey(open[index]) to ref
                }
            targets.filter { registry[it.ref] == null }.forEach { refs[it] = byKey[matchKey(it)].orEmpty() }
        } else {
            targets.filter { registry[it.ref] == null }.forEach { refs[it] = "" }
        }
    }
    return plan.copy(
        items = plan.items.map { it.copy(ref = refs[it].orEmpty()) },
        options = plan.options.map { it.copy(item = it.item.copy(ref = refs[it.item].orEmpty())) },
    )
}

/** Atwater-checked items. Dropping one would leave the meal short without a word, so impossible values fail it. */
internal fun atwaterChecked(items: List<MealItem>): List<MealItem> {
    val validated = AtwaterValidator.validate(items)
    if (validated.rejected.isNotEmpty()) throw EstimationException("An item came with impossible values")
    return validated.items
}

/** Items asking for the same food in the same state share one match. */
private fun matchKey(item: DraftItem): String = "${item.search.lowercase()}|${item.name.lowercase()}|${item.weightState}"
