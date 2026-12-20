package dev.antomanc.kateki.ui.diary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Diary interactions use [Transient] for [DayOverlay], [ComposerState] and [ActiveToast].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel(
    private val repos: DayRepositories,
    private val services: DayServices,
    private val ids: IdSource,
    private val clock: Clock,
    private val language: Language,
    initialSettings: UserSettings,
) : ViewModel(),
    DayActions {
    /** Follows the clock across midnight, checked each time the app comes to the foreground ([onShown]). */
    private val today = MutableStateFlow(LocalDate.now(clock))
    private val date = MutableStateFlow(today.value)
    private val clockTick = MutableStateFlow(0L)
    private val transient = MutableStateFlow(Transient())
    private val undoController: DayUndoController =
        DayUndoController(repos.diary, repos.presets, repos.planDrafts) { plannerFlow.restore(it) }
    private val edits = DayEdits(repos, ids)
    private val toaster = DayToasts(transient, undoController, ids, viewModelScope)
    private val portions = PortionWrites(repos)
    private val sheet = MealSheetEdits(transient, services, portions, viewModelScope)
    private val entryEdits = MealEntryEdits(transient, repos, services, edits, portions, viewModelScope, toaster)
    private val splitter = MealSplitter(transient, repos, edits, viewModelScope, toaster)
    private val closer = MacroCloserFlow(transient, repos, ids, viewModelScope, toaster, italian = language == Language.IT)
    private val dock = DockDraft(transient, services, viewModelScope, toaster)
    private val sittingFlow =
        SittingEdits(transient, repos, portions, ids, date, { state.value }, viewModelScope, toaster, ::leaveOverlay)
    private val transferFlow =
        MealTransferEdits(transient, repos, portions, ids, clock, date, today, { state.value }, viewModelScope, toaster)
    private val timelineFlow =
        TimelineSelectionEdits(
            transient,
            repos,
            portions,
            ids,
            date,
            ::now,
            { state.value },
            transferFlow,
            { product, item, time -> scan.confirm(product, item, time) },
            viewModelScope,
            toaster,
            ::leaveOverlay,
            italian = language == Language.IT,
        )
    private val submissions =
        DaySubmissions(
            transient,
            repos,
            services,
            edits,
            dock,
            sittingFlow,
            ids,
            date,
            today,
            ::now,
            { state.value },
            viewModelScope,
            toaster,
        ) { outcome, keepQuiet -> report(outcome, keepQueuedQuiet = keepQuiet) }
    private val plannerFlow: MealPlannerFlow =
        MealPlannerFlow(transient, repos, services, dock, ids, viewModelScope, toaster, ::plannerDay, ::leaveOverlay)
    private val scan =
        BarcodeScan(transient, services, edits, clock, viewModelScope, toaster, plannerFlow) { day, time ->
            sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
        }
    override val planner: PlannerActions get() = plannerFlow
    override val sittings: SittingActions get() = sittingFlow
    override val transfer: TransferActions get() = transferFlow
    override val timeline: TimelineActions get() = timelineFlow

    private val daySnapshot =
        date.flatMapLatest { day ->
            combine(
                repos.diary.meals(day),
                repos.diary.loggedDates(day.minusDays(WEEK_WINDOW_DAYS), day.plusDays(WEEK_WINDOW_DAYS)),
                repos.plan.targetsOn(day),
                repos.planDrafts.observe(day.toString()),
                repos.diary.quickAddHistory(day, transient, services.background.coroutineContext),
            ) { meals, logged, targets, plan, history ->
                DaySnapshot(day, meals, day.minusDays(1) in logged, logged, targets, plan, history)
            }
        }

    val state: StateFlow<DayUiState> =
        combine(
            daySnapshot,
            combine(repos.presets.presets, repos.foodMemory.memories) { presets, products ->
                presets.toImmutableList() to products.toImmutableList()
            },
            repos.settings.settings,
            combine(transient, scaleMatches(repos.search, transient, repos.settings.settings, language == Language.IT), ::Pair),
            combine(today, clockTick, transferFlow.targetDaySittings) { currentDay, _, targetSittings -> currentDay to targetSittings },
        ) { snapshot, pantry, settings, draft, dayContext ->
            val (ui, matches) = draft
            val (currentDay, targetSittings) = dayContext
            val currentTime = now()
            snapshot.present(currentDay, currentTime, settings, pantry, ui, matches, targetSittings) { meals ->
                sittingFlow.dockTargetSitting(meals, ui.dockTarget, snapshot.day == currentDay, currentTime)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DayUiState.empty(today.value, initialSettings))

    init {
        services.remoteSync?.let(toaster::observeSync)
        // While the closer is open, it follows the day's numbers: a meal landing or a new budget re-ranks it.
        viewModelScope.launch {
            transient
                .map { it.overlay is DayOverlay.MacroCloser }
                .distinctUntilChanged()
                .flatMapLatest { open -> if (open) state.map { it.summary }.distinctUntilChanged() else emptyFlow() }
                .collect(closer::refresh)
        }
    }

    private fun now(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    private fun toast(message: AppMessage, action: ToastAction? = null, undoable: Undoable? = null) =
        toaster.show(message, action, undoable)

    private fun plannerDay(): PlannerDay? {
        val ui = state.value
        if (!ui.isLoaded || ui.date.isBefore(today.value) || date.value != ui.date) return null
        return PlannerDay(ui.date, ui.summary, ui.meals, transient.value.targetTimeOr(now()))
    }

    private fun leaveOverlay(next: DayOverlay) {
        val current = transient.value
        if (current.overlay is DayOverlay.QuickAdd && next !is DayOverlay.QuickAdd) dock.stopDictation()
        timelineFlow.commitInlineEditIfNeeded()
        plannerFlow.beforeLeaving(next)
        scan.close()
        closer.close()
        entryEdits.cancelRefine()
        if (next is DayOverlay.None) {
            transient.update { it.copy(quickAddTime = null, quickAddBack = null) }
        }
        sheet.leave(next)
    }

    override fun onDraftChange(text: String) = submissions.changeDraft(text)

    override fun onQueueEstimate() = submissions.queuePreview()

    override fun onRefinePlate(estimateId: Long, instruction: String) = submissions.refinePlate(estimateId, instruction)

    override fun onCancelEstimate() = submissions.cancelPreview()

    override fun onLogLocal(text: String, item: MealItem) = submissions.logLocal(text, item)

    override fun onSubmit() = submissions.submit()

    private fun report(outcome: EstimateOutcome, keepQueuedQuiet: Boolean = false) {
        when (outcome) {
            EstimateOutcome.Ready, EstimateOutcome.AlreadyInFlight, EstimateOutcome.Settled -> Unit
            EstimateOutcome.Queued -> if (!keepQueuedQuiet) toast(AppMessage.Queued)
            is EstimateOutcome.Failed -> failed(outcome.error.reason)
        }
    }

    private fun failed(reason: EstimationErrorReason) {
        val fixInSettings = reason == EstimationErrorReason.NOT_CONFIGURED || reason == EstimationErrorReason.AUTH
        toast(AppMessage.EstimateFailed(reason), if (fixInSettings) ToastAction.OPEN_SETTINGS else null)
    }

    override fun onDictate() = dock.dictate()

    override fun onDictationDenied() = toast(AppMessage.MicrophoneDenied)

    override fun onOpenCamera() {
        if (transient.value.quickAdd?.estimateRequest != null) return
        val target = transient.value.quickAdd?.let(CameraTarget::QuickAdd) ?: CameraTarget.Dock
        leaveOverlay(DayOverlay.Camera(target = target))
    }

    override fun onPhotoTaken(uri: String) =
        if (transient.value.cameraTarget is CameraTarget.Planner) plannerFlow.photoTaken(uri) else dock.photoTaken(uri)

    override fun onPhotoFailed() = toast(AppMessage.PhotoFailed)

    override fun onRemovePhoto() {
        onCancelEstimate()
        dock.removePhoto()
    }

    override fun onCameraDenied() {
        val qa = transient.value.quickAdd
        when {
            transient.value.planner != null -> plannerFlow.onPlannerOpenCamera()
            qa != null -> leaveOverlay(DayOverlay.Camera(target = CameraTarget.QuickAdd(qa)))
            else -> leaveOverlay(DayOverlay.Camera())
        }
        toast(AppMessage.CameraDenied)
    }

    override fun onBarcode(code: String) =
        scan.onCode(code, date.value, transient.value.targetTimeOr(now()), italian = language == Language.IT)

    override fun onScanLabel() = scan.startLabelScan()

    override fun onKeepScanning() = scan.keepScanning()

    override fun onLabelPhotoTaken(uri: String, label: BarcodeScanState.ScanningLabel) =
        scan.onLabelPhoto(uri, label, date.value, transient.value.targetTimeOr(now()), italian = language == Language.IT)

    override fun onMealClick(mealId: Long, itemId: Long?) {
        timelineFlow.commitInlineEditIfNeeded()
        val meal = state.value.meals.firstOrNull { it.id == mealId } ?: return
        sheet.openMeal(meal, itemId, state.value.sittingForMeal(mealId), date.value, ::failed, ::report, ::leaveOverlay)
    }

    override fun onDismissSheet() {
        if (transient.value.quickAdd?.estimateRequest != null) onCancelEstimate()
        val ui = transient.value
        val target = ui.cameraTarget ?: ui.overlay.scannedFood()?.target
        val backQa = ui.quickAddBack
        val next =
            when {
                target is CameraTarget.Planner -> {
                    target.planner
                }

                target is CameraTarget.QuickAdd -> {
                    target.quickAdd
                }

                backQa != null && ui.overlay.returnsToQuickAdd() -> {
                    transient.update { it.copy(quickAddBack = null) }
                    backQa
                }

                else -> {
                    val closingQa = ui.quickAdd
                    if (closingQa != null && closingQa.reviewId == null && closingQa.plate.isNotEmpty()) {
                        transient.update {
                            it.copy(
                                resumablePlate = closingQa.plate,
                                resumablePlateTime = closingQa.targetTime,
                                resumeAnchor = closingQa.anchorId,
                            )
                        }
                    }
                    DayOverlay.None()
                }
            }
        leaveOverlay(next)
    }

    override fun onClarificationAnswer(mealId: Long, optionIndex: Int) {
        val day = date.value
        viewModelScope.launch {
            val option = edits.answerClarification(day, mealId, optionIndex) ?: return@launch
            toast(AppMessage.ClarificationAnswered(option.label))
        }
    }

    override fun onItemClick(mealId: Long, itemId: Long) = sheet.itemClick(mealId, itemId)

    override fun onItemEditExactGrams(mealId: Long, itemId: Long) = sheet.editExactGrams(mealId, itemId)

    override fun onTogglePanel(panel: MealPanel) = sheet.togglePanel(panel)

    override fun onGramsChange(mealId: Long, itemId: Long, grams: Double?) = entryEdits.gramsChange(mealId, itemId, grams)

    override fun onGramsSettle(mealId: Long, itemId: Long) = entryEdits.gramsSettle(mealId, itemId, ::learnItemGestures)

    override fun onRemoveItem(mealId: Long, itemId: Long) = entryEdits.removeItem(mealId, itemId, date.value, ::learnItemGestures)

    override fun onDeleteMeal(mealId: Long) = entryEdits.deleteMeal(mealId, sittingFlow::cleanUpOrphan, ::leaveOverlay)

    override fun onToastAction(toastId: Long) = toaster.act(toastId)

    override fun onToastTimeout(toastId: Long) = toaster.timeout(toastId)

    override fun onSaveAsPreset() {
        val detail = sheet.editableDetail() ?: return
        val sitting = state.value.sittingFor(detail) ?: return
        if (sitting.isGroup) sittingFlow.saveSittingAsPreset(sitting, detail) else entryEdits.saveMealAsPreset(sitting.primaryId, detail)
    }

    override fun onStartSplit(mealId: Long) = sheet.startSplit(mealId)

    override fun onSplitMeal(share: Double) = splitter.split(share)

    override fun onStartRefine(mealId: Long?) = sheet.startRefine(mealId)

    override fun onToggleEntryMenu(mealId: Long) = sheet.toggleEntryMenu(mealId)

    override fun onUpdateTime(time: LocalTime) {
        val detail = sheet.editableDetail() ?: return
        val sitting = state.value.sittingFor(detail) ?: return
        if (sitting.isGroup) sittingFlow.updateSittingTime(sitting, time) else entryEdits.updateTime(sitting.primaryId, time)
    }

    override fun onDeleteOpen() {
        val detail = sheet.editableDetail() ?: return
        val sitting = state.value.sittingFor(detail) ?: return
        if (sitting.isGroup) sittingFlow.deleteSitting(sitting) else onDeleteMeal(sitting.primaryId)
    }

    override fun onRefine(instruction: String) = entryEdits.refine(instruction, date.value, ::failed)

    override fun onQuickAdd(presetId: Long) = submissions.quickAddPreset(presetId)

    override fun onDeletePreset(presetId: Long) {
        viewModelScope.launch {
            val preset =
                repos.presets.presets
                    .first()
                    .firstOrNull { it.id == presetId } ?: return@launch
            repos.presets.remove(presetId)
            toast(AppMessage.PresetDeleted(preset.name), ToastAction.UNDO, Undoable.PresetDeletion(preset))
        }
    }

    /** Opens Quick macros (inside Quick-Add session when launched from Quick-Add); past days open nothing. */
    override fun onOpenMacroCloser() {
        if (date.value.isBefore(today.value)) return
        val currentQa = transient.value.quickAdd ?: transient.value.quickAddBack
        val savedTime = currentQa?.targetTime ?: transient.value.quickAddTime
        leaveOverlay(DayOverlay.None())
        if (currentQa != null || savedTime != null) {
            transient.update { it.copy(quickAddBack = currentQa, quickAddTime = savedTime) }
        }
        closer.open(state.value.summary)
    }

    override fun onMacroCloserFocusChange(focus: MacroFocus) = closer.focus(focus, state.value.summary)

    override fun onLogCloserSuggestion(index: Int) {
        val day = date.value
        if (day.isBefore(today.value)) return
        val backQa = transient.value.quickAddBack
        if (backQa != null) {
            val open = transient.value.overlay as? DayOverlay.MacroCloser ?: return
            val suggestion = (open.suggestions as? CloserSuggestions.Ready)?.items?.getOrNull(index) ?: return
            timelineFlow.onQuickAddStageItems(suggestion.items)
            return
        }
        closer.log(index, day, transient.value.targetTimeOr(now()), state.value.summary, ::leaveOverlay)
    }

    private fun changeDay(next: LocalDate) {
        if (next == date.value) return
        timelineFlow.commitInlineEditIfNeeded()
        transient.update {
            it.copy(
                selectedRows = persistentSetOf(),
                quickMoveHourOpen = false,
                quickAddBack = null,
                resumablePlate = persistentListOf(),
                resumablePlateTime = null,
            )
        }
        sittingFlow.resetDockTarget()
        leaveOverlay(DayOverlay.None())
        date.value = next
    }

    override fun onPreviousDay() = changeDay(date.value.minusDays(1))

    override fun onNextDay() {
        if (date.value.isBefore(today.value.plusDays(DayUiState.MAX_FUTURE_DAYS))) changeDay(date.value.plusDays(1))
    }

    override fun onOpenDiaryDate(date: LocalDate) = changeDay(date.coerceAtMost(today.value.plusDays(DayUiState.MAX_FUTURE_DAYS)))

    override fun onJumpToToday() = changeDay(today.value)

    override fun onCopyPreviousDay() {
        val targetDay = date.value
        viewModelScope.launch {
            val created = edits.copyPreviousDay(targetDay)
            if (created.isNotEmpty()) toast(AppMessage.DayCopied, ToastAction.UNDO, Undoable.DayCopy(targetDay, created))
        }
    }

    /** Past midnight, a screen that showed today moves on to the new today; one on an older day stays. */
    override fun onShown() {
        val now = LocalDate.now(clock)
        val previous = today.getAndUpdate { now }
        clockTick.update { it + 1 }
        if (previous != now && date.value == previous) changeDay(now)
    }

    override fun onQuickLog(request: QuickLog) {
        onShown()
        changeDay(today.value)
        leaveOverlay(DayOverlay.None())
        transient.update { it.copy(quickLog = request) }
    }

    override fun onQuickLogHandled() = transient.update { it.copy(quickLog = null) }

    /**
     * Another app shared words, a picture ([imageUri], `content:`), or both: they wait in the dock
     * on today, for the user to add a note and send. [DockDraft] copies the picture in first.
     */
    fun onShared(
        text: String?,
        imageUri: String?,
    ) {
        val arrive = { words: String?, photo: String? ->
            dock.stopDictation()
            onShown()
            changeDay(today.value)
            leaveOverlay(DayOverlay.None())
            dock.putShared(words, photo)
        }
        if (imageUri == null) {
            arrive(text, null)
        } else {
            dock.importShared(text, imageUri) { words, photo ->
                arrive(words, photo)
                if (photo == null) onPhotoFailed()
            }
        }
    }

    /** Flips the viewed day between training and rest; back to the schedule clears the override. */
    override fun onToggleDayKind() {
        val day = date.value
        viewModelScope.launch { edits.toggleDayKind(day) }
    }

    private suspend fun learnItemGestures() {
        if (!repos.settings.settings
                .first()
                .knowsItemGestures
        ) {
            repos.settings.update { it.copy(knowsItemGestures = true) }
        }
    }

    /**
     * The screen is gone for good: grams an editor showed (a meal's, or the plan's) are still saved,
     * and any unsent planner photo is deleted. [viewModelScope] is cancelled by now, so all of it
     * runs in the app's scope.
     */
    override fun onCleared() {
        val ui = transient.value
        val inline = ui.inlineGramEdit
        val expanded = ui.mealDetail?.expandedItem
        val mealId = expanded?.mealId?.takeIf { it != 0L } ?: ui.mealDetail?.anchorMealId
        val plan = ui.planner?.let { open -> open.withQuantityCommitted().draft.takeIf { it != open.draft } }
        val plannerPhoto = ui.planner?.photoUri ?: (ui.cameraTarget as? CameraTarget.Planner)?.planner?.photoUri
        services.background.launch {
            if (inline?.draftGrams != null) portions.saveGrams(inline.mealId, inline.itemId, inline.draftGrams)
            if (mealId != null && expanded?.draftGrams != null) portions.saveGrams(mealId, expanded.itemId, expanded.draftGrams)
            plan?.let { repos.planDrafts.save(it) }
            plannerPhoto?.let { services.photos.delete(it) }
        }
        super.onCleared()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val WEEK_WINDOW_DAYS = 14L
    }
}
