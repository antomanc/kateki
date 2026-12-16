package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanRequest
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.aim
import dev.antomanc.kateki.core.model.fitPortions
import dev.antomanc.kateki.core.model.plannerContext
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * The meal planner ([DayOverlay.MealPlanner]): today's draft, kept in [DayRepositories.planDrafts]
 * whenever it changes, and the turns sent to [DayServices.planner]. A target change never calls the
 * AI; it marks the plan out of date until "Ricalcola". While a turn is with the AI the plan takes
 * no edits; leaving the sheet cancels the turn and the dictation, and deletes a photo not sent.
 * Nothing here writes learned portions: the planner's grams are a plan, not a correction.
 *
 * The camera opened from the planner carries it ([CameraTarget.Planner]) and gives it back with
 * the photo or the scanned product. [today] is null when another day is on screen; [show]
 * replaces whatever is open over the day.
 */
internal class MealPlannerFlow(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val services: DayServices,
    private val edits: DayEdits,
    private val dock: DockDraft,
    private val ids: IdSource,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    private val today: () -> PlannerDay?,
    private val show: (DayOverlay) -> Unit,
) : PlannerActions,
    PlannedProducts,
    PlannedItemRestore {
    private var openJob: Job? = null
    private var planJob: Job? = null
    private var turnId = 0L

    /** The open planner, unless a turn is with the AI: then the plan takes no edits. */
    private fun editable(): DayOverlay.MealPlanner? = transient.value.planner?.takeUnless { it.isPlanning }

    /** Applies [transform] to the editable planner and saves the draft if it changed. */
    private fun edit(transform: (DayOverlay.MealPlanner) -> DayOverlay.MealPlanner) {
        val open = editable() ?: return
        val next = transform(open)
        transient.update { ui -> if (ui.overlay == open) ui.copy(overlay = next) else ui }
        if (next.draft != open.draft) save(next.draft)
    }

    private fun save(draft: MealPlanDraft) {
        scope.launch { repos.planDrafts.save(draft) }
    }

    private fun deletePhoto(uri: String) {
        services.background.launch { services.photos.delete(uri) }
    }

    override fun onOpenMealPlanner() {
        val day = today() ?: return
        if (transient.value.planner != null || transient.value.cameraTarget is CameraTarget.Planner) return
        val parentQa = transient.value.quickAdd ?: transient.value.quickAddBack
        if (parentQa != null) {
            transient.update { it.copy(quickAddBack = parentQa, quickAddTime = parentQa.targetTime) }
        }
        openJob?.cancel()
        openJob =
            scope.launch {
                val saved = repos.planDrafts.observe(day.date.toString()).first()
                val current = today()
                if (current == null || current.date != day.date) return@launch
                if (transient.value.planner != null || transient.value.cameraTarget is CameraTarget.Planner) return@launch
                show(saved?.let(::plannerFor) ?: freshPlanner(current.date.toString(), current.summary))
            }
    }

    /** Called before the day's overlay becomes [next]: a planner left for good stops its turn and drops its photo. */
    fun beforeLeaving(next: DayOverlay) {
        val current = transient.value.overlay
        val left = current as? DayOverlay.MealPlanner ?: (current.cameraTarget() as? CameraTarget.Planner)?.planner ?: return
        if (current is DayOverlay.MealPlanner) dock.stopDictation()
        if (next is DayOverlay.MealPlanner || next.cameraTarget() is CameraTarget.Planner) return
        openJob?.cancel()
        turnId++
        planJob?.cancel()
        if (next is DayOverlay.None && next.selectedMealId == null) edit { it.withQuantityCommitted() }
        left.photoUri?.let(::deletePhoto)
    }

    override fun onPlannerTargetModeChange(mode: MealPlanTargetMode) {
        val day = today() ?: return
        edit { it.withTargetMode(mode, day.summary) }
    }

    override fun onPlannerCustomFieldChange(
        field: PlannerTargetField,
        value: String,
    ) = edit { it.withCustomField(field, value) }

    override fun onPlannerInstructionChange(text: String) = edit { it.copy(instruction = text) }

    override fun onPlannerDictate() {
        val open = editable() ?: return
        dock.dictateInto(open.instruction.trim()) { ui, text -> ui.withPlanner { it.copy(instruction = text) } }
    }

    override fun onPlannerOpenCamera() {
        val open = editable() ?: return
        val committed = open.withQuantityCommitted()
        if (committed.draft != open.draft) save(committed.draft)
        show(DayOverlay.Camera(target = CameraTarget.Planner(committed)))
    }

    /** The camera's photo joins the planner's next turn, replacing one not sent yet, and the planner comes back. */
    fun photoTaken(uri: String) {
        var replaced: String? = null
        transient.update { ui ->
            replaced = null
            val planner = (ui.cameraTarget as? CameraTarget.Planner)?.planner ?: return@update ui
            replaced = planner.photoUri?.takeIf { it != uri }
            ui.copy(overlay = planner.copy(photoUri = uri))
        }
        replaced?.let(::deletePhoto)
    }

    override suspend fun add(
        code: String,
        product: BrandedProduct,
        expected: BarcodeScanState.Session,
        italian: Boolean,
    ): Boolean {
        val item = edits.productItem(product, italian) ?: return false
        var back: DayOverlay.MealPlanner? = null
        transient.update { ui ->
            back = null
            val camera = ui.overlay as? DayOverlay.Camera
            val planner = (camera?.target as? CameraTarget.Planner)?.planner
            if (camera?.scanState != expected || planner == null) return@update ui
            back = planner.withScanned(PlannedBarcodeProduct(code, item))
            ui.copy(overlay = back)
        }
        back?.let { repos.planDrafts.save(it.draft) }
        return true
    }

    override fun onPlannerRemovePhoto() {
        val photo = editable()?.photoUri ?: return
        edit { it.copy(photoUri = null) }
        deletePhoto(photo)
    }

    override fun onPlannerRemoveScannedProduct(barcode: String) =
        edit { planner ->
            planner.copy(draft = planner.draft.copy(scannedProducts = planner.draft.scannedProducts.filterNot { it.barcode == barcode }))
        }

    override fun onPlannerToggleScannedPin(barcode: String) =
        edit { planner ->
            val products = planner.draft.scannedProducts.map { if (it.barcode == barcode) it.copy(pinned = !it.pinned) else it }
            planner.copy(draft = planner.draft.copy(scannedProducts = products))
        }

    override fun onPlannerSubmit() = plan(recalculate = false)

    override fun onPlannerFit(preview: MealPlanProposal) {
        val day = today() ?: return
        val draft = editable()?.withQuantityCommitted()?.draft ?: return
        if (!draft.isStale || draft.dateKey != day.date.toString()) return
        val fit = draft.proposal?.fitPortions(draft.target.aim(day.summary).required) ?: return
        if (fit == preview) {
            edit { it.copy(draft = draft.afterRecalculate(fit), expandedItem = null, status = MealPlannerStatus.Idle) }
        }
    }

    override fun onPlannerRecalculate() = plan(recalculate = true)

    /**
     * Sends a turn: the words, the photo and the products not sent yet, or, to [recalculate], none
     * of them and the plan to adapt to its new target. The words and photo stay until it lands; a
     * failure keeps them and the plan so far, for another try.
     */
    private fun plan(recalculate: Boolean) {
        val day = today() ?: return
        val open = editable() ?: return
        if (if (recalculate) open.draft.proposal == null else !open.canSubmit) return
        dock.stopDictation()
        val ready = open.withQuantityCommitted()
        if (ready.draft != open.draft) save(ready.draft)
        val turn = ++turnId
        planJob?.cancel()
        transient.update { ui -> ui.withPlanner { ready.copy(status = MealPlannerStatus.Planning, expandedItem = null) } }
        planJob = scope.launch { runTurn(turn, day, ready, recalculate) }
    }

    private suspend fun runTurn(
        turn: Long,
        day: PlannerDay,
        ready: DayOverlay.MealPlanner,
        recalculate: Boolean,
    ) {
        val draft = ready.draft
        val instruction = if (recalculate) "" else ready.instruction.trim()
        val photo = if (recalculate) null else ready.photoUri
        try {
            val phaseContext =
                repos.plan
                    .observeActivePhase()
                    .first()
                    ?.plannerContext(day.date)
            val request =
                MealPlanRequest(
                    instruction = instruction,
                    target = draft.target,
                    summary = day.summary,
                    diet =
                        repos.settings.settings
                            .first()
                            .diet,
                    photoUri = photo,
                    todayMeals = day.todayMeals,
                    currentProposal = draft.proposal,
                    scannedProducts = if (recalculate) emptyList() else draft.scannedProducts,
                    excludedNames = draft.excludedNames,
                    history = draft.history,
                    phaseContext = phaseContext,
                )
            val proposal = services.planner.plan(request)
            if (turn != turnId) return
            val next =
                if (recalculate) {
                    draft.afterRecalculate(proposal)
                } else {
                    draft.afterTurn(proposal, MealPlanTurn(instruction, photo != null, proposal.note))
                }
            finishTurn(next, recalculate, photo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: EstimationException) {
            failTurn(turn, e.reason)
        } catch (_: IOException) {
            failTurn(turn, EstimationErrorReason.PROVIDER)
        } catch (_: IllegalStateException) {
            failTurn(turn, EstimationErrorReason.PROVIDER)
        }
    }

    private suspend fun finishTurn(
        next: MealPlanDraft,
        recalculate: Boolean,
        photo: String?,
    ) {
        transient.update { ui ->
            ui.withPlanner {
                if (recalculate) {
                    it.copy(draft = next, status = MealPlannerStatus.Idle)
                } else {
                    it.copy(draft = next, instruction = "", photoUri = null, status = MealPlannerStatus.Idle)
                }
            }
        }
        repos.planDrafts.save(next)
        photo?.let(::deletePhoto)
    }

    private fun failTurn(
        turn: Long,
        reason: EstimationErrorReason,
    ) {
        if (turn == turnId) transient.update { ui -> ui.withPlanner { it.copy(status = MealPlannerStatus.Error(reason)) } }
    }

    /** Opens the item's editor, or closes it; grams the editor showed are kept either way. */
    override fun onPlannerItemClick(itemId: Long) =
        edit { planner ->
            val committed = planner.withQuantityCommitted()
            committed.copy(expandedItem = if (committed.expandedItem?.itemId == itemId) null else ExpandedItem(itemId))
        }

    override fun onPlannerGramsChange(
        itemId: Long,
        grams: Double?,
    ) = edit { planner ->
        val expanded = planner.expandedItem?.takeIf { it.itemId == itemId }
        if (expanded == null) planner else planner.copy(expandedItem = expanded.copy(draftGrams = grams))
    }

    override fun onPlannerGramsSettle(itemId: Long) =
        edit { planner -> if (planner.expandedItem?.itemId == itemId) planner.withQuantityCommitted() else planner }

    override fun onPlannerTogglePin(itemId: Long) =
        edit { planner ->
            val committed = planner.withQuantityCommitted()
            committed.copy(draft = committed.draft.withItem(itemId) { it.copy(pinned = !it.pinned) })
        }

    override fun onPlannerRemoveItem(itemId: Long) {
        val open = editable() ?: return
        val (draft, removal) = open.withQuantityCommitted().draft.withoutItem(itemId) ?: return
        edit { it.copy(draft = draft, expandedItem = it.expandedItem?.takeUnless { expanded -> expanded.itemId == itemId }) }
        toaster.show(AppMessage.ItemRemoved(removal.item.item.name), ToastAction.UNDO, removal)
    }

    override suspend fun restore(removal: Undoable.PlannedItemRemoval) {
        val open = transient.value.planner
        if (open != null && open.draft.dateKey == removal.dateKey) {
            edit { it.copy(draft = it.draft.withRestored(removal)) }
            return
        }
        val saved = repos.planDrafts.observe(removal.dateKey).first() ?: return
        repos.planDrafts.save(saved.withRestored(removal))
    }

    override fun onPlannerToggleNutrients() = transient.update { ui -> ui.withPlanner { it.copy(showNutrients = !it.showNutrients) } }

    /** Keeps the plan among the usuals, without a photo; the sheet stays open on it. */
    override fun onPlannerSaveAsPreset() {
        edit { it.withQuantityCommitted() }
        val proposal = editable()?.draft?.proposal?.takeIf { it.items.isNotEmpty() } ?: return
        scope.launch {
            if (repos.presets.presets
                    .first()
                    .any { it.name.equals(proposal.title, ignoreCase = true) }
            ) {
                return@launch
            }
            repos.presets.add(Preset(ids.next(), proposal.title, proposal.asMealItems().map { it.copy(id = ids.next()) }, photo = null))
            toaster.show(AppMessage.SavedAsPreset, null, null)
        }
    }

    /** Logs the plan now as a ready meal, with no photo (a fridge is not the meal), and drops the draft. */
    override fun onPlannerLogMeal() {
        val day = today() ?: return
        val draft = editable()?.withQuantityCommitted()?.draft ?: return
        val proposal = draft.proposal?.takeIf { it.items.isNotEmpty() } ?: return
        val meal = Meal(ids.next(), day.time, proposal.title, MealState.Ready(proposal.asMealItems().map { it.copy(id = ids.next()) }))
        val parent = transient.value.quickAddBack
        if (parent != null) {
            val entries = meal.items.map { PlateEntry(ids.next(), it, meal) }
            transient.update { it.copy(quickAddBack = null) }
            show(parent.copy(plate = (parent.plate + entries).toImmutableList(), focusInput = false))
            return
        }
        show(DayOverlay.None(selectedMealId = meal.id))
        scope.launch {
            repos.diary.upsert(day.date, meal)
            repos.planDrafts.clear(day.date.toString())
            toaster.show(AppMessage.PresetAdded(proposal.title), ToastAction.UNDO, Undoable.PlanLogged(day.date, meal.id, draft))
        }
    }

    override fun onPlannerReset() {
        val day = today() ?: return
        val open = transient.value.planner ?: return
        turnId++
        planJob?.cancel()
        dock.stopDictation()
        open.photoUri?.let(::deletePhoto)
        transient.update { ui -> ui.withPlanner { freshPlanner(day.date.toString(), day.summary) } }
        scope.launch { repos.planDrafts.clear(day.date.toString()) }
    }

    private companion object {
        fun DayOverlay.cameraTarget(): CameraTarget? = (this as? DayOverlay.Camera)?.target
    }
}
