package dev.antomanc.kateki.ui.diary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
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
 * The diary tab. What the repositories do not own lives in [Transient], one state machine per
 * concern: the [DayOverlay] (nothing, the camera with its [BarcodeScanState], one meal's sheet, the
 * macro closer, or the meal planner), the [ComposerState], and the [ActiveToast] with the undo it
 * carries ([DayToasts]).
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
    private val sheet = MealSheetEdits(transient, repos, services, edits, viewModelScope, toaster)
    private val splitter = MealSplitter(transient, repos, edits, viewModelScope, toaster)
    private val closer = MacroCloserFlow(transient, repos, ids, viewModelScope, toaster, italian = language == Language.IT)
    private val dock = DockDraft(transient, services, viewModelScope, toaster)
    private val sittingFlow =
        SittingEdits(transient, repos, ids, clock, date, today, { state.value }, viewModelScope, toaster, ::leaveOverlay)
    private val plannerFlow: MealPlannerFlow =
        MealPlannerFlow(transient, repos, services, edits, dock, ids, viewModelScope, toaster, ::plannerDay, ::leaveOverlay)
    private val scan =
        BarcodeScan(transient, services, edits, clock, viewModelScope, toaster, plannerFlow) { day, time ->
            sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
        }
    override val planner: PlannerActions get() = plannerFlow
    override val sittings: SittingActions get() = sittingFlow

    private val daySnapshot =
        date.flatMapLatest { day ->
            combine(
                repos.diary.meals(day),
                repos.diary.loggedDates(day.minusDays(RECENT_DAYS), day.minusDays(1)),
                repos.plan.targetsOn(day),
                repos.planDrafts.observe(day.toString()),
            ) { meals, logged, targets, plan ->
                DaySnapshot(day, meals, day.minusDays(1) in logged, targets, logged.size, plan)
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
            combine(today, clockTick) { currentDay, _ -> currentDay },
        ) { snapshot, pantry, settings, draft, currentDay ->
            val (ui, matches) = draft
            snapshot.present(currentDay, settings, pantry, ui, matches) { meals ->
                sittingFlow.dockTargetSitting(meals, ui.dockTarget, snapshot.day == currentDay, now())
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DayUiState.empty(today.value, initialSettings))

    init {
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

    private fun toast(
        message: AppMessage,
        action: ToastAction? = null,
        undoable: Undoable? = null,
    ) = toaster.show(message, action, undoable)

    /** Viewed day as the planner sees it; null while a past day (or nothing yet) is on screen. */
    private fun plannerDay(): PlannerDay? {
        val ui = state.value
        if (!ui.isLoaded || ui.date.isBefore(today.value) || date.value != ui.date) return null
        return PlannerDay(ui.date, ui.summary, ui.meals, now())
    }

    private fun leaveOverlay(next: DayOverlay) {
        plannerFlow.beforeLeaving(next)
        scan.close()
        closer.close()
        sheet.leave(next)
    }

    override fun onDraftChange(text: String) = transient.update { it.copy(draft = text) }

    /** Sends the draft on the currently viewed day: words, a photo, or both. */
    override fun onLogLocal(text: String, item: MealItem) {
        val day = date.value
        val current = state.value
        if (day != current.date || current.draft != text || item !in current.localResults) return
        val ui = transient.value
        if (ui.draft != text || ui.draftPhoto != null || ui.composer != ComposerState.Idle) return
        if (!transient.compareAndSet(ui, ui.copy(draft = ""))) return
        val time = now()
        viewModelScope.launch {
            val joined = sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
            val ready = MealState.Ready(listOf(item.copy(id = ids.next())))
            val meal = Meal(ids.next(), joined?.entryTime ?: time, item.name, ready, groupId = joined?.groupId)
            repos.diary.upsert(day, meal)
            if (joined != null) {
                sittingFlow.notifyJoined(day, meal.id, joined)
            } else {
                toast(AppMessage.PresetAdded(item.name), ToastAction.UNDO, Undoable.DirectAdd(day, meal.id))
            }
        }
    }

    override fun onSubmit() {
        val text = transient.value.draft.trim()
        val photo = transient.value.draftPhoto
        if (text.isEmpty() && photo == null) return
        dock.stopDictation()
        transient.update { it.copy(draft = "", draftPhoto = null) }
        val day = date.value
        val time = now()
        val input = MealInput(text, photoUri = photo)
        viewModelScope.launch {
            val assignment = sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
            val pending =
                Meal(
                    ids.next(),
                    assignment?.entryTime ?: time,
                    text,
                    MealState.Pending(input),
                    photo = photo,
                    groupId = assignment?.groupId,
                )
            sittingFlow.notifyJoined(day, pending.id, assignment)
            report(services.estimator.submit(day, pending), keepQueuedQuiet = assignment != null)
        }
    }

    private fun report(
        outcome: EstimateOutcome,
        keepQueuedQuiet: Boolean = false,
    ) {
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

    override fun onOpenCamera() = leaveOverlay(DayOverlay.Camera())

    override fun onPhotoTaken(uri: String) =
        if (transient.value.cameraTarget is CameraTarget.Planner) plannerFlow.photoTaken(uri) else dock.photoTaken(uri)

    override fun onPhotoFailed() = toast(AppMessage.PhotoFailed)

    override fun onRemovePhoto() = dock.removePhoto()

    /** No camera, but the sheet opens anyway: its gallery works without the permission. */
    override fun onCameraDenied() {
        if (transient.value.planner != null) plannerFlow.onPlannerOpenCamera() else leaveOverlay(DayOverlay.Camera())
        toast(AppMessage.CameraDenied)
    }

    /** The camera read a barcode; [BarcodeScan] decides whether to look it up. */
    override fun onBarcode(code: String) = scan.onCode(code, date.value, now(), italian = language == Language.IT)

    override fun onScanLabel() = scan.startLabelScan()

    override fun onKeepScanning() = scan.keepScanning()

    override fun onLabelPhotoTaken(
        uri: String,
        label: BarcodeScanState.ScanningLabel,
    ) = scan.onLabelPhoto(uri, label, date.value, now(), italian = language == Language.IT)

    /**
     * Opens a ready meal's sheet. A failed or queued meal is estimated again instead; one still
     * being estimated, or a failed one with nothing to estimate from, has no sheet to open.
     */
    override fun onMealClick(mealId: Long, itemId: Long?) {
        val meal = state.value.meals.firstOrNull { it.id == mealId } ?: return
        if (meal.status == MealStatus.PENDING) return
        when {
            meal.status in RETRYABLE && meal.input != null -> {
                val day = date.value
                viewModelScope.launch { report(services.estimator.retry(day, meal)) }
            }

            meal.status == MealStatus.ERROR -> {
                failed(meal.errorReason ?: EstimationErrorReason.UNREADABLE)
            }

            transient.value.mealDetail?.mealId != mealId -> {
                leaveOverlay(DayOverlay.MealDetail(mealId, itemId?.let(::ExpandedItem)))
            }
        }
    }

    /** Closes what is open; a camera opened from the planner goes back to it. */
    override fun onDismissSheet() =
        leaveOverlay((transient.value.cameraTarget as? CameraTarget.Planner)?.planner ?: DayOverlay.None())

    override fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    ) {
        val day = date.value
        viewModelScope.launch {
            val option = edits.answerClarification(day, mealId, optionIndex) ?: return@launch
            toast(AppMessage.ClarificationAnswered(option.label))
        }
    }

    override fun onItemClick(itemId: Long) = sheet.itemClick(itemId)

    override fun onTogglePanel(panel: MealPanel) = sheet.togglePanel(panel)

    override fun onGramsChange(
        mealId: Long,
        itemId: Long,
        grams: Int,
    ) = sheet.gramsChange(mealId, itemId, grams)

    override fun onGramsSettle(
        mealId: Long,
        itemId: Long,
    ) = sheet.gramsSettle(mealId, itemId, ::learnItemGestures)

    override fun onRemoveItem(itemId: Long) = sheet.removeItem(itemId, date.value, ::learnItemGestures)

    override fun onDeleteMeal(mealId: Long) {
        if (transient.value.mealDetail?.let { it.mealId == mealId && it.isRefining } == true) return
        viewModelScope.launch {
            val (day, meal) = repos.diary.find(mealId) ?: return@launch
            repos.diary.delete(day, mealId)
            sittingFlow.cleanUpOrphan(day, meal)
            when (val overlay = transient.value.overlay) {
                is DayOverlay.MealDetail -> if (overlay.mealId == mealId) leaveOverlay(DayOverlay.None())
                is DayOverlay.None -> if (overlay.selectedMealId == mealId) transient.update { it.copy(overlay = DayOverlay.None()) }
                is DayOverlay.SittingDetail, is DayOverlay.Camera, is DayOverlay.MacroCloser, is DayOverlay.MealPlanner -> Unit
            }
            toast(AppMessage.MealDeleted, ToastAction.UNDO, Undoable.MealDeletion(day, meal))
        }
    }

    override fun onToastAction(toastId: Long) = toaster.act(toastId)

    override fun onToastTimeout(toastId: Long) = toaster.timeout(toastId)

    override fun onSaveAsPreset() {
        val detail = sheet.editableDetail() ?: return
        viewModelScope.launch {
            val meal = sheet.portions.savedMeal(detail) ?: return@launch
            edits.saveAsPreset(meal)
            toast(AppMessage.SavedAsPreset)
        }
    }

    override fun onRepeatMeal() {
        val detail = sheet.editableDetail() ?: return
        viewModelScope.launch {
            val meal = sheet.portions.savedMeal(detail) ?: return@launch
            val day = if (date.value.isAfter(today.value)) date.value else today.value
            val copy = edits.repeat(meal, day, now())
            if (date.value != day) sittingFlow.resetDockTarget()
            leaveOverlay(DayOverlay.None(selectedMealId = copy.id))
            date.value = day
            toast(AppMessage.Repeated(onToday = day == today.value), ToastAction.UNDO, Undoable.Repeat(mapOf(day to copy.id)))
        }
    }

    override fun onScheduleMeal(days: Set<LocalDate>) = sheet.schedule(days, date.value, today.value)

    override fun onSplitMeal(share: Double) = splitter.split(share)

    override fun onUpdateMealTime(time: LocalTime) = sheet.updateTime(time, date.value)

    override fun onRefine(instruction: String) = sheet.refine(instruction, date.value, ::failed)

    override fun onQuickAdd(presetId: Long) {
        val day = date.value
        val time = now()
        viewModelScope.launch {
            val (preset, meal, assignment) =
                edits.addPreset(presetId, day, time) { sittingFlow.claimTargetForNewMeal(day, day == today.value, time) }
                    ?: return@launch
            transient.update { it.copy(draft = "") }
            if (assignment != null) sittingFlow.notifyJoined(day, meal.id, assignment) else toast(AppMessage.PresetAdded(preset.name))
        }
    }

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

    /** The closer plans what is left of today or a future day: on past days the hero's macros open nothing. */
    override fun onOpenMacroCloser() {
        if (date.value.isBefore(today.value)) return
        leaveOverlay(DayOverlay.None())
        closer.open(state.value.summary)
        onDismissCloserHint()
    }

    override fun onDismissCloserHint() {
        viewModelScope.launch {
            if (!repos.settings.settings
                    .first()
                    .knowsMacroCloser
            ) {
                repos.settings.update { it.copy(knowsMacroCloser = true) }
            }
        }
    }

    override fun onMacroCloserFocusChange(focus: MacroFocus) = closer.focus(focus, state.value.summary)

    override fun onLogCloserSuggestion(index: Int) {
        val day = date.value
        if (day.isBefore(today.value)) return
        closer.log(index, day, now(), state.value.summary, ::leaveOverlay)
    }

    /** Moves to [next], closing what was open over the day left behind. */
    private fun changeDay(next: LocalDate) {
        if (next == date.value) return
        sittingFlow.resetDockTarget()
        leaveOverlay(DayOverlay.None())
        date.value = next
    }

    override fun onPreviousDay() = changeDay(date.value.minusDays(1))

    override fun onNextDay() {
        if (date.value.isBefore(today.value.plusDays(DayUiState.MAX_FUTURE_DAYS))) changeDay(date.value.plusDays(1))
    }

    override fun onOpenDiaryDate(date: LocalDate) = changeDay(date.coerceAtMost(today.value))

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
     * The screen is gone for good: grams a ruler showed (a meal's, or the plan's) are still saved,
     * and any unsent planner photo is deleted. [viewModelScope] is cancelled by now, so all of it
     * runs in the app's scope.
     */
    override fun onCleared() {
        val ui = transient.value
        val expanded = ui.mealDetail?.expandedItem
        val mealId = ui.mealDetail?.mealId
        val plan = ui.planner?.let { open -> open.withRulerCommitted().draft.takeIf { it != open.draft } }
        val plannerPhoto = ui.planner?.photoUri ?: (ui.cameraTarget as? CameraTarget.Planner)?.planner?.photoUri
        services.background.launch {
            if (mealId != null && expanded?.draftGrams != null) sheet.portions.saveGrams(mealId, expanded.itemId, expanded.draftGrams)
            plan?.let { repos.planDrafts.save(it) }
            plannerPhoto?.let { services.photos.delete(it) }
        }
        super.onCleared()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L

        /** The week looked back on for the closer's tip, and the logged days in it that earn the tip. */
        const val RECENT_DAYS = 7L
        val RETRYABLE = setOf(MealStatus.ERROR, MealStatus.QUEUED)
    }
}
