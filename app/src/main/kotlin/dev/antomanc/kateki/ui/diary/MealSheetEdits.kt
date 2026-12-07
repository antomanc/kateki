package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** How the day's helpers show a toast: the ViewModel owns it, with the undo it carries. */
internal fun interface Toaster {
    fun show(
        message: AppMessage,
        action: ToastAction?,
        undoable: Undoable?,
    )
}

/**
 * The open meal's sheet ([DayOverlay.MealDetail]): the ruler, the panels, the correction, and
 * leaving the sheet. While a correction runs the meal takes no other edit, and grams the ruler
 * showed but had not saved are saved, never dropped, whenever the sheet or the ruler closes.
 */
internal class MealSheetEdits(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val services: DayServices,
    private val edits: DayEdits,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    private var refineJob: Job? = null

    /** The open meal's sheet, unless a correction is running: then the meal takes no edits. */
    fun editableDetail(): DayOverlay.MealDetail? = transient.value.mealDetail?.takeUnless { it.isRefining }

    /** Replaces whatever is open with [next]: a running correction is cancelled, unsaved grams are saved. */
    fun leave(next: DayOverlay) {
        refineJob?.cancel()
        val left = transient.getAndUpdate { it.copy(overlay = next) }.overlay as? DayOverlay.MealDetail ?: return
        collapse(left)
    }

    suspend fun saveGrams(
        mealId: Long,
        itemId: Long,
        grams: Int,
    ) {
        val day = repos.diary.find(mealId)?.date ?: return
        repos.diary.updateMeal(day, mealId) { meal ->
            meal.withItems(meal.items.map { if (it.id == itemId) it.copy(grams = grams.toDouble()) else it })
        }
    }

    /** Saves grams the open ruler shows but has not saved yet. */
    private fun collapse(detail: DayOverlay.MealDetail) {
        val expanded = detail.expandedItem ?: return
        val grams = expanded.draftGrams ?: return
        scope.launch { saveGrams(detail.mealId, expanded.itemId, grams) }
    }

    /** Opens the ingredient's ruler (closing any panel), or closes it. */
    fun itemClick(itemId: Long) {
        val detail = editableDetail() ?: return
        collapse(detail)
        val next = if (detail.expandedItem?.itemId == itemId) null else ExpandedItem(itemId)
        transient.update { ui -> ui.withMealDetail { it.copy(expandedItem = next, activePanel = MealPanel.None) } }
    }

    /** Opens [panel] (closing the ruler), or closes it if it is the one open. */
    fun togglePanel(panel: MealPanel) {
        val detail = editableDetail() ?: return
        collapse(detail)
        val next = if (detail.activePanel == panel) MealPanel.None else panel
        transient.update { ui -> ui.withMealDetail { it.copy(expandedItem = null, activePanel = next) } }
    }

    fun gramsChange(
        itemId: Long,
        grams: Int,
    ) {
        editableDetail() ?: return
        transient.update { ui -> ui.withMealDetail { it.copy(expandedItem = ExpandedItem(itemId, grams)) } }
    }

    /** The ruler came to rest: its grams are saved, confirmed, and remembered for the food. */
    fun gramsSettle(
        itemId: Long,
        learnGestures: suspend () -> Unit,
    ) {
        val detail = editableDetail() ?: return
        val draft = detail.expandedItem?.takeIf { it.itemId == itemId }
        val grams = draft?.draftGrams
        scope.launch {
            if (grams != null) {
                saveGrams(detail.mealId, itemId, grams)
                transient.update { ui ->
                    ui.withMealDetail { if (it.expandedItem == draft) it.copy(expandedItem = ExpandedItem(itemId)) else it }
                }
            }
            val item =
                repos.diary
                    .find(detail.mealId)
                    ?.meal
                    ?.items
                    ?.firstOrNull { it.id == itemId } ?: return@launch
            toaster.show(AppMessage.GramsRemembered(item.grams.toInt(), item.name), null, null)
            learnGestures()
            repos.foodMemory.recordPortion(item)
        }
    }

    fun removeItem(
        itemId: Long,
        day: LocalDate,
        learnGestures: suspend () -> Unit,
    ) {
        val detail = editableDetail() ?: return
        scope.launch {
            val removed = edits.removeItem(day, detail.mealId, itemId) ?: return@launch
            transient.update { ui -> ui.withMealDetail { if (it.expandedItem?.itemId == itemId) it.copy(expandedItem = null) else it } }
            toaster.show(AppMessage.ItemRemoved(removed.item.name), ToastAction.UNDO, removed)
            learnGestures()
        }
    }

    fun updateTime(
        time: LocalTime,
        day: LocalDate,
    ) {
        val mealId = editableDetail()?.mealId ?: return
        val normalized = time.truncatedTo(ChronoUnit.MINUTES)
        scope.launch {
            repos.diary.updateMeal(day, mealId) { it.copy(time = normalized) }
            toaster.show(AppMessage.TimeUpdated(normalized), null, null)
        }
    }

    /** Sends a correction for the open meal; until it lands (or the sheet closes) the meal takes no other edit. */
    fun refine(
        instruction: String,
        day: LocalDate,
        onFailed: (EstimationErrorReason) -> Unit,
    ) {
        val text = instruction.trim()
        val detail = editableDetail() ?: return
        if (text.isEmpty()) return
        val pending = detail.expandedItem
        transient.update { ui ->
            ui.withMealDetail {
                if (it.mealId == detail.mealId) it.copy(isRefining = true, expandedItem = null, activePanel = MealPanel.None) else it
            }
        }
        refineJob =
            scope.launch {
                try {
                    pending?.draftGrams?.let { saveGrams(detail.mealId, pending.itemId, it) }
                    val meal = repos.diary.find(detail.mealId)?.meal ?: return@launch
                    val diet =
                        repos.settings.settings
                            .first()
                            .diet
                    try {
                        val refined = services.engine.refine(meal, text, diet)
                        repos.diary.updateMeal(day, meal.id) { it.withItems(refined.items).withoutClarification() }
                        toaster.show(AppMessage.Refined, null, null)
                    } catch (e: EstimationException) {
                        onFailed(e.reason)
                    }
                } finally {
                    transient.update { ui -> ui.withMealDetail { if (it.mealId == detail.mealId) it.copy(isRefining = false) else it } }
                }
            }
    }
}
