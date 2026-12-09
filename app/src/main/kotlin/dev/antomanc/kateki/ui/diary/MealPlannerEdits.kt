package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.PlannedIngredient

// The planner's edits as pure functions of its state; MealPlannerFlow saves and shows them.

private const val MAX_TARGET_DIGITS = 5

/** The planner aimed at [mode]; a plan made for another target waits for "Ricalcola". */
internal fun DayOverlay.MealPlanner.withTargetMode(
    mode: MealPlanTargetMode,
    summary: DaySummary,
): DayOverlay.MealPlanner {
    if (mode == draft.target.mode) return this
    val filled =
        if (mode == MealPlanTargetMode.CUSTOM && listOf(customKcal, customProtein, customCarbs, customFat).all { it.isEmpty() }) {
            // An empty custom target asks nothing: it starts from this plan's energy, or what is left of today.
            val kcal = draft.proposal?.totals?.kcal ?: summary.remainingKcal.takeIf { it > 0 }
            copy(customKcal = kcal?.toString().orEmpty())
        } else {
            this
        }
    val target =
        when (mode) {
            MealPlanTargetMode.FREE -> MealPlanTarget.Free
            MealPlanTargetMode.REMAINING_TODAY -> MealPlanTarget.RemainingToday
            MealPlanTargetMode.CUSTOM -> filled.customTarget
        }
    return filled.retargeted(target)
}

/** One custom number typed (digits only); the target follows it. */
internal fun DayOverlay.MealPlanner.withCustomField(
    field: PlannerTargetField,
    value: String,
): DayOverlay.MealPlanner {
    val digits = value.filter(Char::isDigit).take(MAX_TARGET_DIGITS)
    val typed =
        when (field) {
            PlannerTargetField.KCAL -> copy(customKcal = digits)
            PlannerTargetField.PROTEIN -> copy(customProtein = digits)
            PlannerTargetField.CARBS -> copy(customCarbs = digits)
            PlannerTargetField.FAT -> copy(customFat = digits)
        }
    return if (draft.target is MealPlanTarget.Custom) typed.retargeted(typed.customTarget) else typed
}

private fun DayOverlay.MealPlanner.retargeted(target: MealPlanTarget): DayOverlay.MealPlanner {
    if (target == draft.target) return this
    return copy(draft = draft.copy(target = target))
}

/** Grams the open ruler shows but has not saved, kept and pinned: the person chose them. */
internal fun DayOverlay.MealPlanner.withRulerCommitted(): DayOverlay.MealPlanner {
    val expanded = expandedItem ?: return this
    val grams = expanded.draftGrams ?: return this
    return copy(
        draft = draft.withItem(expanded.itemId) { it.copy(item = it.item.copy(grams = grams.toDouble()), pinned = true) },
        expandedItem = expanded.copy(draftGrams = null),
    )
}

/** The proposal with [transform] applied to the item [itemId]. */
internal fun MealPlanDraft.withItem(
    itemId: Long,
    transform: (PlannedIngredient) -> PlannedIngredient,
): MealPlanDraft {
    val proposal = proposal ?: return this
    return copy(proposal = proposal.copy(items = proposal.items.map { if (it.item.id == itemId) transform(it) else it }))
}

/**
 * The proposal without [itemId], whose name joins the exclusions so no refinement brings it
 * back; null when there is no such item. The removal carries what undo needs.
 */
internal fun MealPlanDraft.withoutItem(itemId: Long): Pair<MealPlanDraft, Undoable.PlannedItemRemoval>? {
    val proposal = proposal ?: return null
    val index = proposal.items.indexOfFirst { it.item.id == itemId }
    if (index < 0) return null
    val removed = proposal.items[index]
    val name = removed.item.name
    val excluded = if (excludedNames.any { it.equals(name, ignoreCase = true) }) excludedNames else excludedNames + name
    val next = copy(proposal = proposal.copy(items = proposal.items - removed), excludedNames = excluded)
    return next to Undoable.PlannedItemRemoval(dateKey, index, removed, excludedNames)
}

/** The item [removal] took out, back in its place, with the exclusions from before it. */
internal fun MealPlanDraft.withRestored(removal: Undoable.PlannedItemRemoval): MealPlanDraft {
    val proposal = proposal ?: return this
    if (proposal.items.any { it.item.id == removal.item.item.id }) return this
    val items = proposal.items.toMutableList().apply { add(removal.index.coerceAtMost(size), removal.item) }
    return copy(proposal = proposal.copy(items = items), excludedNames = removal.excludedBefore)
}

/** A scanned product waiting for the next turn; scanning the same code again replaces it and clears any exclusion. */
internal fun DayOverlay.MealPlanner.withScanned(product: PlannedBarcodeProduct): DayOverlay.MealPlanner {
    val name = product.item.name.trim()
    val excluded = draft.excludedNames.filterNot { it.trim().equals(name, ignoreCase = true) }
    val scanned = draft.scannedProducts.filterNot { it.barcode == product.barcode } + product
    return copy(draft = draft.copy(scannedProducts = scanned, excludedNames = excluded))
}

/**
 * The draft once a turn has landed: the new proposal, planned for the target it was sent with, the
 * turn in the history, and no pending products, since every one sent is part of the plan now (or
 * was left out on purpose).
 */
internal fun MealPlanDraft.afterTurn(
    proposal: MealPlanProposal,
    turn: MealPlanTurn,
): MealPlanDraft = copy(proposal = proposal, plannedTarget = target, scannedProducts = emptyList(), history = history + turn)

/** The draft once a target recalculation has landed: keeps pending scanned products and history intact. */
internal fun MealPlanDraft.afterRecalculate(proposal: MealPlanProposal): MealPlanDraft =
    copy(proposal = proposal, plannedTarget = target)
