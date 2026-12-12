package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Whether [itemId]'s ruler is the one open in this sheet of [mealId]. */
private fun DayOverlay.MealDetail.isActiveRuler(
    mealId: Long,
    itemId: Long,
) = this.mealId == mealId && !isRefining && expandedItem?.itemId == itemId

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
    val portions = PortionWrites(repos)

    /** The open meal's sheet, unless a correction is running: then the meal takes no edits. */
    fun editableDetail(): DayOverlay.MealDetail? = transient.value.mealDetail?.takeUnless { it.isRefining }

    /** Replaces whatever is open with [next]: a running correction is cancelled, unsaved grams are saved. */
    fun leave(next: DayOverlay) {
        refineJob?.cancel()
        val left = transient.getAndUpdate { it.copy(overlay = next) }.overlay as? DayOverlay.MealDetail ?: return
        collapse(left)
    }

    /** Consume the panel before writing. Each date gets its own fresh, ungrouped copy at the original time. */
    fun schedule(days: Set<LocalDate>, viewed: LocalDate, today: LocalDate) {
        val detail = editableDetail()?.takeIf { it.activePanel == MealPanel.Scheduling } ?: return
        val allowed = today..today.plusDays(DayUiState.MAX_FUTURE_DAYS)
        val dates = days.filter { it in allowed && it != viewed }.sorted()
        if (dates.isEmpty()) return
        togglePanel(MealPanel.Scheduling)
        scope.launch {
            val meal = portions.savedMeal(detail) ?: return@launch
            val copies = edits.schedule(meal, dates)
            toaster.show(AppMessage.Scheduled(copies.size), ToastAction.UNDO, Undoable.Repeat(copies))
        }
    }

    /** Saves grams the open ruler shows but has not saved yet. */
    private fun collapse(detail: DayOverlay.MealDetail) {
        val expanded = detail.expandedItem ?: return
        val grams = expanded.draftGrams ?: return
        scope.launch { portions.saveGrams(detail.mealId, expanded.itemId, grams) }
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

    /**
     * The ruler of [itemId] moved. Only the open ruler of the open meal counts: a ruler still
     * animating out of a closed row or sheet keeps reporting, and is ignored.
     */
    fun gramsChange(
        mealId: Long,
        itemId: Long,
        grams: Int,
    ) {
        transient.update { ui ->
            ui.withMealDetail { detail ->
                if (detail.isActiveRuler(mealId, itemId)) detail.copy(expandedItem = ExpandedItem(itemId, grams)) else detail
            }
        }
    }

    /** The ruler came to rest: its grams are saved quietly without noisy toasts or implicit portion learning. */
    fun gramsSettle(
        mealId: Long,
        itemId: Long,
        learnGestures: suspend () -> Unit,
    ) {
        val detail = editableDetail()?.takeIf { it.isActiveRuler(mealId, itemId) } ?: return
        val grams = detail.expandedItem?.draftGrams
        scope.launch {
            // Keep the ruler's preview until it closes. Room can still be publishing the previous portion.
            if (grams != null) portions.saveGrams(detail.mealId, itemId, grams)
            learnGestures()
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
                    pending?.draftGrams?.let { portions.saveGrams(detail.mealId, pending.itemId, it) }
                    val meal = repos.diary.find(detail.mealId)?.meal ?: return@launch
                    val diet =
                        repos.settings.settings
                            .first()
                            .diet
                    try {
                        val refined = services.engine.refine(meal, text, diet)
                        val corrected = meal.withItems(refined.items).withoutClarification()
                        repos.diary.updateMeal(day, meal.id) { it.copy(state = corrected.state) }
                        transient.update { ui -> ui.withMealDetail { it.copy(correctionRevision = it.correctionRevision + 1) } }
                        toaster.show(AppMessage.Refined, ToastAction.UNDO, Undoable.Correction(day, meal, corrected.state))
                    } catch (e: EstimationException) {
                        onFailed(e.reason)
                    }
                } finally {
                    transient.update { ui -> ui.withMealDetail { if (it.mealId == detail.mealId) it.copy(isRefining = false) else it } }
                }
            }
    }
}

/**
 * The batch split's confirm in the open meal's sheet ([MealPanel.Splitting]). It is consumed at
 * once, by closing the panel, before anything is written: a double tap splits once.
 */
internal class MealSplitter(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val edits: DayEdits,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    /**
     * Splits the open meal into a [share] portion and a preset for the rest. The split panel's
     * confirm is consumed at once (the panel closes before anything is written), so a second tap
     * finds nothing to confirm; the result is toasted for the meal that was split.
     */
    fun split(share: Double) {
        val detail = transient.value.mealDetail?.takeIf { !it.isRefining && it.activePanel == MealPanel.Splitting } ?: return
        var consumed = false
        transient.update { ui ->
            consumed = false
            ui.withMealDetail {
                if (it == detail) {
                    consumed = true
                    it.copy(expandedItem = null, activePanel = MealPanel.None)
                } else {
                    it
                }
            }
        }
        if (!consumed) return
        scope.launch {
            val (day, meal) = repos.diary.find(detail.mealId) ?: return@launch
            val (kept, preset) = edits.split(meal, day, share)
            toaster.show(
                AppMessage.Split(NutritionCalculator.mealTotals(kept.items).kcal),
                ToastAction.UNDO,
                Undoable.Split(day, meal, preset.id),
            )
        }
    }
}

/** One serialized writer shared by the ruler, the correction field, scheduling and teardown. */
internal class PortionWrites(private val repos: DayRepositories) {
    private val gramWrites = Mutex()

    suspend fun saveGrams(
        mealId: Long,
        itemId: Long,
        grams: Int,
    ) = gramWrites.withLock {
        val saved = repos.diary.find(mealId) ?: return@withLock
        val item = saved.meal.items.firstOrNull { it.id == itemId } ?: return@withLock
        if (item.grams == grams.toDouble()) return@withLock
        repos.diary.updateMeal(saved.date, mealId) { meal ->
            meal.withItems(meal.items.map { if (it.id == itemId) it.copy(grams = grams.toDouble()) else it })
        }
    }

    /** Snapshot the displayed portion before repeating or saving, even mid-gesture. */
    suspend fun savedMeal(detail: DayOverlay.MealDetail): Meal? {
        val expanded = detail.expandedItem
        expanded?.draftGrams?.let { saveGrams(detail.mealId, expanded.itemId, it) }
        return gramWrites.withLock { repos.diary.find(detail.mealId)?.meal }
    }
}
