package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.data.DatedMeal
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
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

/** Whether [itemId] in [mealId]'s editor is the one active in this sheet. */
private fun DayOverlay.MealDetail.isActiveItem(
    mealId: Long,
    itemId: Long,
) = !isRefining &&
    expandedItem?.let {
        it.itemId == itemId && (it.mealId == mealId || (it.mealId == 0L && anchorMealId == mealId))
    } == true

private fun DayOverlay.MealDetail.expandedMealId(expanded: ExpandedItem): Long = expanded.mealId.takeIf { it != 0L } ?: anchorMealId

private fun MutableStateFlow<Transient>.openReadyMeal(
    meal: Meal,
    itemId: Long?,
    sitting: MealSitting?,
    leaveOverlay: (DayOverlay) -> Unit,
) {
    val sittingKey = sitting?.key ?: "m:${meal.id}"
    val autoItem = itemId ?: meal.items.singleOrNull()?.id
    val current = value.mealDetail
    val sameTarget = current?.sittingKey == sittingKey && current.anchorMealId == meal.id
    if (!sameTarget || (itemId != null && current.expandedItem?.itemId != itemId)) {
        leaveOverlay(
            DayOverlay.MealDetail(
                sittingKey = sittingKey,
                anchorMealId = meal.id,
                expandedItem = autoItem?.let { ExpandedItem(itemId = it, mealId = meal.id) },
            ),
        )
    }
}

/** How the day's helpers show a toast: the ViewModel owns it, with the undo it carries. */
internal fun interface Toaster {
    fun show(
        message: AppMessage,
        action: ToastAction?,
        undoable: Undoable?,
    )
}

/**
 * Overlay navigation, editors, panels, and entry menus for [DayOverlay.MealDetail]. While a
 * correction runs the sheet takes no edits, and unsettled editor grams are saved whenever a
 * editor or sheet closes.
 */
internal class MealSheetEdits(
    private val transient: MutableStateFlow<Transient>,
    private val services: DayServices,
    private val portions: PortionWrites,
    private val scope: CoroutineScope,
) {
    /** The open food sheet, unless a correction is running: then the sheet takes no edits. */
    fun editableDetail(): DayOverlay.MealDetail? = transient.value.mealDetail?.takeUnless { it.isRefining }

    /** Replaces whatever is open with [next]: unsaved editor grams are saved. */
    fun leave(next: DayOverlay) {
        val left = transient.getAndUpdate { it.copy(overlay = next) }.overlay as? DayOverlay.MealDetail ?: return
        collapse(left)
    }

    /** Opens a ready meal's sheet (auto-expanding single-item editors), retries queued/failed meals, or reports errors. */
    fun openMeal(
        meal: Meal,
        itemId: Long?,
        sitting: MealSitting?,
        day: LocalDate,
        onFailed: (EstimationErrorReason) -> Unit,
        report: (EstimateOutcome) -> Unit,
        leaveOverlay: (DayOverlay) -> Unit,
    ) {
        when (meal.status) {
            MealStatus.REVIEW -> {
                val proposal = (meal.state as dev.antomanc.kateki.core.model.MealState.Review).proposal
                val estimate = meal.copy(state = proposal)
                val entries = proposal.items.map { PlateEntry(it.id, it, estimate) }
                leaveOverlay(DayOverlay.QuickAdd(meal.time, plate = entries.toImmutableList(), focusInput = false, reviewId = meal.id))
            }

            MealStatus.PENDING -> {
                return
            }

            MealStatus.QUEUED -> {
                if (meal.input != null) scope.launch { report(services.estimator.retry(day, meal)) }
            }

            MealStatus.ERROR -> {
                if (meal.input != null) {
                    scope.launch { report(services.estimator.retry(day, meal)) }
                } else {
                    onFailed(meal.errorReason ?: EstimationErrorReason.UNREADABLE)
                }
            }

            MealStatus.READY -> {
                transient.openReadyMeal(meal, itemId, sitting, leaveOverlay)
            }
        }
    }

    /** Saves grams the open editor shows but has not saved yet. */
    private fun collapse(detail: DayOverlay.MealDetail) {
        val expanded = detail.expandedItem ?: return
        val grams = expanded.draftGrams ?: return
        scope.launch { portions.saveGrams(detail.expandedMealId(expanded), expanded.itemId, grams) }
    }

    /** Opens [itemId]'s editor in [mealId] (closing any open panel), or closes it. */
    fun itemClick(
        mealId: Long,
        itemId: Long,
    ) {
        val detail = editableDetail() ?: return
        collapse(detail)
        val current = detail.expandedItem
        val same = current != null && current.itemId == itemId && detail.expandedMealId(current) == mealId
        val next = if (same) null else ExpandedItem(itemId = itemId, mealId = mealId)
        transient.update { ui ->
            ui.withMealDetail {
                it.copy(
                    expandedItem = next,
                    activePanel = MealPanel.None,
                    splitMealId = null,
                    expandedEntryMenuMealId = null,
                )
            }
        }
    }

    /** Opens [itemId]'s exact-gram editor directly in 1 tap, even if collapsed. */
    fun editExactGrams(
        mealId: Long,
        itemId: Long,
    ) {
        val detail = editableDetail() ?: return
        val current = detail.expandedItem
        val same = current != null && current.itemId == itemId && detail.expandedMealId(current) == mealId
        if (!same) collapse(detail)
        val next =
            ExpandedItem(
                itemId = itemId,
                draftGrams = if (same) current.draftGrams else null,
                mealId = mealId,
                editingExactGrams = true,
            )
        transient.update { ui ->
            ui.withMealDetail {
                it.copy(
                    expandedItem = next,
                    activePanel = MealPanel.None,
                    splitMealId = null,
                    expandedEntryMenuMealId = null,
                )
            }
        }
    }

    /** Opens [panel] (closing the editor), or closes it if it is the one open. */
    fun togglePanel(panel: MealPanel) {
        val detail = editableDetail() ?: return
        collapse(detail)
        val next = if (detail.activePanel == panel) MealPanel.None else panel
        val splitTarget = if (next == MealPanel.Splitting) detail.splitMealId ?: detail.anchorMealId else null
        transient.update { ui ->
            ui.withMealDetail {
                it.copy(
                    expandedItem = null,
                    activePanel = next,
                    splitMealId = splitTarget,
                    expandedEntryMenuMealId = null,
                )
            }
        }
    }

    /** Opens the batch-split panel targeting [mealId]. */
    fun startSplit(mealId: Long) {
        val detail = editableDetail() ?: return
        collapse(detail)
        transient.update { ui ->
            ui.withMealDetail {
                it.copy(
                    expandedItem = null,
                    activePanel = MealPanel.Splitting,
                    splitMealId = mealId,
                    expandedEntryMenuMealId = null,
                )
            }
        }
    }

    /** Selects (or clears) [mealId] for the inline AI refine field inside a grouped sitting. */
    fun startRefine(mealId: Long?) {
        val detail = editableDetail() ?: return
        collapse(detail)
        transient.update { ui ->
            ui.withMealDetail {
                it.copy(
                    refineMealId = mealId,
                    expandedEntryMenuMealId = null,
                )
            }
        }
    }

    /** Expands or collapses the inline `•••` action row for [mealId] inside a grouped sitting. */
    fun toggleEntryMenu(mealId: Long) {
        if (editableDetail() == null) return
        transient.update { ui ->
            ui.withMealDetail {
                val next = if (it.expandedEntryMenuMealId == mealId) null else mealId
                it.copy(expandedEntryMenuMealId = next)
            }
        }
    }
}

/**
 * Repository writes and AI refinements scoped to the open food sheet: gram edits, item removal,
 * time updates, preset saving, deletion, and AI refinement.
 */
internal class MealEntryEdits(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val services: DayServices,
    private val edits: DayEdits,
    private val portions: PortionWrites,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) {
    private var refineJob: Job? = null

    private fun editableDetail(): DayOverlay.MealDetail? = transient.value.mealDetail?.takeUnless { it.isRefining }

    fun cancelRefine() {
        refineJob?.cancel()
    }

    fun gramsChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    ) {
        transient.update { ui ->
            ui.withMealDetail { detail ->
                if (detail.isActiveItem(mealId, itemId)) {
                    detail.copy(
                        expandedItem =
                            ExpandedItem(
                                itemId = itemId,
                                draftGrams = grams,
                                mealId = mealId,
                                editingExactGrams = detail.expandedItem?.editingExactGrams == true,
                            ),
                    )
                } else {
                    detail
                }
            }
        }
    }

    fun gramsSettle(
        mealId: Long,
        itemId: Long,
        learnGestures: suspend () -> Unit,
    ) {
        val detail = editableDetail()?.takeIf { it.isActiveItem(mealId, itemId) } ?: return
        val expanded = detail.expandedItem
        val grams = expanded?.draftGrams
        if (expanded?.editingExactGrams == true) {
            transient.update { ui ->
                ui.withMealDetail {
                    if (it.isActiveItem(mealId, itemId)) it.copy(expandedItem = expanded.copy(editingExactGrams = false)) else it
                }
            }
        }
        scope.launch {
            if (grams != null) portions.saveGrams(mealId, itemId, grams)
            learnGestures()
        }
    }

    fun removeItem(
        mealId: Long,
        itemId: Long,
        day: LocalDate,
        learnGestures: suspend () -> Unit,
    ) {
        // The timeline swipes one food out with no sheet open, so only a running correction
        // blocks the write; the transient update below no-ops when no detail is open.
        if (transient.value.mealDetail?.isRefining == true) return
        scope.launch {
            val removed = edits.removeItem(day, mealId, itemId) ?: return@launch
            transient.update { ui ->
                ui.withMealDetail { detail ->
                    val match = detail.expandedItem?.let { it.itemId == itemId && detail.expandedMealId(it) == mealId } == true
                    if (match) detail.copy(expandedItem = null) else detail
                }
            }
            toaster.show(AppMessage.ItemRemoved(removed.item.name), ToastAction.UNDO, removed)
            learnGestures()
        }
    }

    fun updateTime(
        mealId: Long,
        time: LocalTime,
    ) {
        val detail = editableDetail() ?: return
        val normalized = time.truncatedTo(ChronoUnit.MINUTES)
        transient.update { ui ->
            ui.withMealDetail { if (it.sittingKey == detail.sittingKey) it.copy(activePanel = MealPanel.None) else it }
        }
        scope.launch {
            val saved = repos.diary.find(mealId) ?: return@launch
            if (saved.meal.time.truncatedTo(ChronoUnit.MINUTES) == normalized) return@launch
            repos.diary.replaceMeals(emptyList(), listOf(DatedMeal(saved.date, saved.meal.copy(time = normalized))))
            toaster.show(AppMessage.TimeUpdated(normalized), ToastAction.UNDO, Undoable.Transfer(emptyList(), listOf(saved)))
        }
    }

    fun saveMealAsPreset(
        mealId: Long,
        detail: DayOverlay.MealDetail,
    ) {
        scope.launch {
            val meal = portions.savedMeal(mealId, detail) ?: return@launch
            edits.saveAsPreset(meal)
            toaster.show(AppMessage.SavedAsPreset, null, null)
        }
    }

    fun deleteMeal(
        mealId: Long,
        cleanUpOrphan: suspend (LocalDate, Meal) -> Unit,
        leaveOverlay: (DayOverlay) -> Unit,
    ) {
        if (transient.value.mealDetail?.let { it.isRefining && (it.refineMealId ?: it.anchorMealId) == mealId } == true) return
        scope.launch {
            val (day, meal) = repos.diary.find(mealId) ?: return@launch
            repos.diary.delete(day, mealId)
            cleanUpOrphan(day, meal)
            val overlay = transient.value.overlay
            if (overlay is DayOverlay.MealDetail && overlay.sittingKey == "m:$mealId" && overlay.anchorMealId == mealId) {
                leaveOverlay(DayOverlay.None())
            } else if (overlay is DayOverlay.None && overlay.selectedMealId == mealId) {
                transient.update { it.copy(overlay = DayOverlay.None()) }
            }
            toaster.show(AppMessage.MealDeleted, ToastAction.UNDO, Undoable.MealDeletion(day, meal))
        }
    }

    fun refine(
        instruction: String,
        day: LocalDate,
        onFailed: (EstimationErrorReason) -> Unit,
    ) {
        val text = instruction.trim()
        val detail = editableDetail() ?: return
        if (text.isEmpty()) return
        val targetMealId = detail.refineMealId ?: detail.anchorMealId
        transient.update { ui ->
            ui.withMealDetail {
                if (it.sittingKey == detail.sittingKey) {
                    it.copy(
                        isRefining = true,
                        expandedItem = null,
                        activePanel = MealPanel.None,
                        splitMealId = null,
                        expandedEntryMenuMealId = null,
                    )
                } else {
                    it
                }
            }
        }
        refineJob =
            scope.launch {
                try {
                    portions.commitExpanded(detail)
                    val meal = repos.diary.find(targetMealId)?.meal ?: return@launch
                    val diet =
                        repos.settings.settings
                            .first()
                            .diet
                    try {
                        val refined = services.engine.refine(meal, text, diet)
                        val corrected = meal.markReady(refined.items, refined.clarification)
                        repos.diary.updateMeal(day, meal.id) { if (it.state == meal.state) it.copy(state = corrected.state) else it }
                        transient.update { ui ->
                            ui.withMealDetail {
                                if (it.sittingKey == detail.sittingKey) {
                                    it.copy(correctionRevision = it.correctionRevision + 1, refineMealId = null)
                                } else {
                                    it
                                }
                            }
                        }
                        toaster.show(AppMessage.Refined, ToastAction.UNDO, Undoable.Correction(day, meal, corrected.state))
                    } catch (e: EstimationException) {
                        onFailed(e.reason)
                    }
                } finally {
                    transient.update { ui ->
                        ui.withMealDetail { if (it.sittingKey == detail.sittingKey) it.copy(isRefining = false) else it }
                    }
                }
            }
    }
}

/**
 * The batch split's confirm in the open sheet ([MealPanel.Splitting]). It is consumed at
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
     * Splits the targeted meal into a [share] portion and a preset for the rest. The split panel's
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
                    it.copy(expandedItem = null, activePanel = MealPanel.None, splitMealId = null)
                } else {
                    it
                }
            }
        }
        if (!consumed) return
        val targetMealId = detail.splitMealId ?: detail.anchorMealId
        scope.launch {
            val (day, meal) = repos.diary.find(targetMealId) ?: return@launch
            val (kept, preset) = edits.split(meal, day, share)
            toaster.show(
                AppMessage.Split(NutritionCalculator.mealTotals(kept.items).kcal),
                ToastAction.UNDO,
                Undoable.Split(day, meal, preset.id),
            )
        }
    }
}

/** One serialized writer shared by the editor, the correction field, scheduling and teardown. */
internal class PortionWrites(private val repos: DayRepositories) {
    private val gramWrites = Mutex()

    suspend fun saveGrams(
        mealId: Long,
        itemId: Long,
        grams: Double,
    ) = gramWrites.withLock {
        val saved = repos.diary.find(mealId) ?: return@withLock
        val item = saved.meal.items.firstOrNull { it.id == itemId } ?: return@withLock
        if (item.grams == grams) return@withLock
        repos.diary.updateMeal(saved.date, mealId) { meal ->
            meal.withItems(meal.items.map { if (it.id == itemId) it.copy(grams = grams) else it })
        }
    }

    /** Saves any unsettled editor preview from [detail] onto its owning meal. */
    suspend fun commitExpanded(detail: DayOverlay.MealDetail) {
        val expanded = detail.expandedItem ?: return
        val grams = expanded.draftGrams ?: return
        val mealId = expanded.mealId.takeIf { it != 0L } ?: detail.anchorMealId
        saveGrams(mealId, expanded.itemId, grams)
    }

    /** Snapshot the displayed portion of [mealId] before repeating or saving, even mid-gesture. */
    suspend fun savedMeal(
        mealId: Long,
        detail: DayOverlay.MealDetail,
    ): Meal? {
        commitExpanded(detail)
        return gramWrites.withLock { repos.diary.find(mealId)?.meal }
    }
}
