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
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.ShareLaunch
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
 * concern: the [DayOverlay] (nothing, the camera with its [BarcodeScanState], one meal's sheet, or
 * the macro closer),
 * the [ComposerState], and the [ActiveToast] with the undo it carries.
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
    private val transient = MutableStateFlow(Transient())
    private val undoController = DayUndoController(repos.diary, repos.presets, repos.foodMemory)
    private val edits = DayEdits(repos, ids)
    private val toaster = Toaster(::toast)
    private val sheet = MealSheetEdits(transient, repos, services, edits, viewModelScope, toaster)
    private val scan = BarcodeScan(transient, services, edits, clock, viewModelScope, toaster)
    private val closer = MacroCloserFlow(transient, repos, ids, viewModelScope, toaster, italian = language == Language.IT)
    private var dictationJob: Job? = null

    private val daySnapshot =
        date.flatMapLatest { day ->
            combine(
                repos.diary.meals(day),
                repos.diary.meals(day.minusDays(1)).map { prev -> prev.any { it.status == MealStatus.READY } },
                repos.plan.targetsOn(day),
            ) { meals, hasPrev, targets -> DaySnapshot(day, meals, hasPrev, targets) }
        }

    val state: StateFlow<DayUiState> =
        combine(
            daySnapshot,
            repos.presets.presets,
            repos.settings.settings,
            transient,
            today,
        ) { snapshot, presets, settings, ui, currentDay ->
            val meals = snapshot.meals.withDraft(ui.overlay)
            DayUiState(
                date = snapshot.day,
                today = currentDay,
                meals = meals.toImmutableList(),
                summary = NutritionCalculator.summary(meals, snapshot.targets.targets),
                dayKind = snapshot.targets.kind,
                presets = presets.toImmutableList(),
                settings = settings,
                hasPreviousDayMeals = snapshot.hasPreviousDayMeals,
                draft = ui.draft,
                draftPhoto = ui.draftPhoto,
                composer = ui.composer,
                overlay = ui.overlay,
                toast = ui.toast?.toast,
                quickLog = ui.quickLog,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DayUiState.empty(today.value, initialSettings))

    private fun now(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    /** Shows [message]; the toast it replaces closes its undo window, which commits its undoable. */
    private fun toast(
        message: AppMessage,
        action: ToastAction? = null,
        undoable: Undoable? = null,
    ) {
        val shown = ActiveToast(Toast(ids.next(), message, action), undoable)
        transient
            .getAndUpdate { it.copy(toast = shown) }
            .toast
            ?.undoable
            ?.let(::finalize)
    }

    private fun finalize(undoable: Undoable) {
        viewModelScope.launch { undoController.finalize(undoable) }
    }

    /** The open meal as it is saved now, wherever the day screen is. */
    private suspend fun openMeal(): Meal? {
        val mealId = transient.value.mealDetail?.mealId ?: return null
        return repos.diary.find(mealId)?.meal
    }

    private fun editableDetail(): DayOverlay.MealDetail? = sheet.editableDetail()

    private fun leaveOverlay(next: DayOverlay) {
        scan.close()
        closer.close()
        sheet.leave(next)
    }

    override fun onDraftChange(text: String) = transient.update { it.copy(draft = text) }

    /** Sends the draft on the currently viewed day: words, a photo, or both. */
    override fun onSubmit() {
        val text = transient.value.draft.trim()
        val photo = transient.value.draftPhoto
        if (text.isEmpty() && photo == null) return
        dictationJob?.cancel()
        transient.update { it.copy(draft = "", draftPhoto = null) }
        val day = date.value
        val input = MealInput(text, photoUri = photo)
        val pending = Meal(ids.next(), now(), text, MealState.Pending(input), photo = photo)
        viewModelScope.launch { report(services.estimator.submit(day, pending)) }
    }

    private fun report(outcome: EstimateOutcome) {
        when (outcome) {
            EstimateOutcome.Ready, EstimateOutcome.AlreadyInFlight -> Unit
            EstimateOutcome.Queued -> toast(AppMessage.Queued)
            is EstimateOutcome.Failed -> failed(outcome.error.reason)
        }
    }

    private fun failed(reason: EstimationErrorReason) {
        val fixInSettings = reason == EstimationErrorReason.NOT_CONFIGURED || reason == EstimationErrorReason.AUTH
        toast(AppMessage.EstimateFailed(reason), if (fixInSettings) ToastAction.OPEN_SETTINGS else null)
    }

    override fun onDictate() {
        if (transient.value.composer is ComposerState.Dictating) {
            services.dictation.stop()
            return
        }
        val typed = transient.value.draft.trim()
        transient.update { it.copy(composer = ComposerState.Dictating(baseText = typed)) }
        dictationJob =
            viewModelScope.launch {
                try {
                    services.dictation.listen().collect { event ->
                        when (event) {
                            is DictationEvent.Partial -> transient.update { it.copy(draft = joinWords(typed, event.text)) }
                            is DictationEvent.Final -> transient.update { it.copy(draft = joinWords(typed, event.text)) }
                            is DictationEvent.Failed -> toast(AppMessage.DictationFailed(event.problem))
                        }
                    }
                } finally {
                    transient.update { it.copy(composer = ComposerState.Idle) }
                }
            }
    }

    override fun onDictationDenied() = toast(AppMessage.MicrophoneDenied)

    override fun onOpenCamera() = leaveOverlay(DayOverlay.Camera())

    override fun onPhotoTaken(uri: String) {
        val replaced = transient.value.draftPhoto
        transient.update { ui ->
            ui.copy(draftPhoto = uri, overlay = if (ui.overlay is DayOverlay.Camera) DayOverlay.None() else ui.overlay)
        }
        replaced?.let { viewModelScope.launch { services.photos.delete(it) } }
    }

    override fun onPhotoFailed() = toast(AppMessage.PhotoFailed)

    override fun onRemovePhoto() {
        val photo = transient.value.draftPhoto ?: return
        transient.update { it.copy(draftPhoto = null) }
        viewModelScope.launch { services.photos.delete(photo) }
    }

    override fun onCameraDenied() = toast(AppMessage.CameraDenied)

    /** The camera read a barcode; [BarcodeScan] decides whether to look it up. */
    override fun onBarcode(code: String) = scan.onCode(code, date.value, now(), italian = language == Language.IT)

    override fun onScanLabel() = scan.startLabelScan()

    override fun onKeepScanning() = scan.keepScanning()

    override fun onLabelPhotoTaken(uri: String) = scan.onLabelPhoto(uri, date.value, now(), italian = language == Language.IT)

    /**
     * Opens a ready meal's sheet. A failed or queued meal is estimated again instead; one still
     * being estimated, or a failed one with nothing to estimate from, has no sheet to open.
     */
    override fun onMealClick(mealId: Long) {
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
                leaveOverlay(DayOverlay.MealDetail(mealId))
            }
        }
    }

    override fun onDismissSheet() = leaveOverlay(DayOverlay.None())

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
        itemId: Long,
        grams: Int,
    ) = sheet.gramsChange(itemId, grams)

    override fun onGramsSettle(itemId: Long) = sheet.gramsSettle(itemId, ::learnItemGestures)

    override fun onRemoveItem(itemId: Long) = sheet.removeItem(itemId, date.value, ::learnItemGestures)

    override fun onDeleteMeal(mealId: Long) {
        if (transient.value.mealDetail?.let { it.mealId == mealId && it.isRefining } == true) return
        viewModelScope.launch {
            val (day, meal) = repos.diary.find(mealId) ?: return@launch
            repos.diary.delete(day, mealId)
            when (val overlay = transient.value.overlay) {
                is DayOverlay.MealDetail -> if (overlay.mealId == mealId) leaveOverlay(DayOverlay.None())
                is DayOverlay.None -> if (overlay.selectedMealId == mealId) transient.update { it.copy(overlay = DayOverlay.None()) }
                is DayOverlay.Camera, is DayOverlay.MacroCloser -> Unit
            }
            toast(AppMessage.MealDeleted, ToastAction.UNDO, Undoable.MealDeletion(day, meal))
        }
    }

    override fun onToastAction() {
        val action =
            transient.value.toast
                ?.toast
                ?.action ?: return
        val active = transient.getAndUpdate { it.copy(toast = null) }.toast ?: return
        when (action) {
            ToastAction.UNDO -> {
                active.undoable?.let { viewModelScope.launch { undoController.undo(it) } }
            }

            // The screen switches to the settings tab; here the toast just goes, and the selection with it.
            ToastAction.OPEN_SETTINGS -> {
                transient.update { ui -> if (ui.overlay is DayOverlay.None) ui.copy(overlay = DayOverlay.None()) else ui }
            }
        }
    }

    override fun onToastTimeout(toastId: Long) {
        var expired: ActiveToast? = null
        transient.update { ui ->
            expired = ui.toast?.takeIf { it.toast.id == toastId }
            if (expired != null) ui.copy(toast = null) else ui
        }
        expired?.undoable?.let(::finalize)
    }

    override fun onSaveAsPreset() {
        editableDetail() ?: return
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            edits.saveAsPreset(meal)
            toast(AppMessage.SavedAsPreset)
        }
    }

    override fun onRepeatMeal() {
        editableDetail() ?: return
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val day = today.value
            val copy = edits.repeat(meal, day, now())
            leaveOverlay(DayOverlay.None(selectedMealId = copy.id))
            date.value = day
            toast(AppMessage.Repeated, ToastAction.UNDO, Undoable.Repeat(day, copy.id))
        }
    }

    override fun onSplitMeal(share: Double) {
        editableDetail() ?: return
        val day = date.value
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val (kept, preset) = edits.split(meal, day, share)
            transient.update { ui -> ui.withMealDetail { it.copy(expandedItem = null, activePanel = MealPanel.None) } }
            toast(AppMessage.Split(NutritionCalculator.mealTotals(kept.items).kcal), ToastAction.UNDO, Undoable.Split(day, meal, preset.id))
        }
    }

    override fun onUpdateMealTime(time: LocalTime) = sheet.updateTime(time, date.value)

    override fun onRefine(instruction: String) = sheet.refine(instruction, date.value, ::failed)

    override fun onQuickAdd(presetId: Long) {
        val day = date.value
        val time = now()
        viewModelScope.launch {
            val preset = edits.addPreset(presetId, day, time) ?: return@launch
            transient.update { it.copy(draft = "") }
            toast(AppMessage.PresetAdded(preset.name))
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

    override fun onOpenMacroCloser() {
        leaveOverlay(DayOverlay.None())
        closer.open(state.value.summary)
    }

    override fun onMacroCloserFocusChange(focus: MacroFocus) = closer.focus(focus, state.value.summary)

    override fun onLogCloserSuggestion(index: Int) = closer.log(index, date.value, now(), ::leaveOverlay)

    /** Moves to [next], closing what was open over the day left behind. */
    private fun changeDay(next: LocalDate) {
        if (next == date.value) return
        leaveOverlay(DayOverlay.None())
        date.value = next
    }

    override fun onPreviousDay() = changeDay(date.value.minusDays(1))

    override fun onNextDay() {
        if (date.value < today.value) changeDay(date.value.plusDays(1))
    }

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
     * Another app shared words, a photo already copied in ([photoUri]), or both: they wait in the
     * dock on today, after what was typed, for the user to add a note and send. A shared photo
     * replaces an unsent one.
     */
    fun onSharedMeal(
        text: String?,
        photoUri: String?,
    ) {
        dictationJob?.cancel()
        onShown()
        changeDay(today.value)
        leaveOverlay(DayOverlay.None())
        val replaced = transient.value.draftPhoto?.takeIf { photoUri != null && it != photoUri }
        transient.update { ui ->
            ui.copy(
                draft = text?.let { joinWords(ui.draft.trim(), it).take(ShareLaunch.MAX_TEXT) } ?: ui.draft,
                draftPhoto = photoUri ?: ui.draftPhoto,
                quickLog = QuickLog.WRITE,
            )
        }
        replaced?.let { viewModelScope.launch { services.photos.delete(it) } }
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
     * The screen is gone for good: the toast's undo window closes now, so a removed ingredient is
     * still learned, and grams the ruler showed are still saved. [viewModelScope] is cancelled by
     * now, so both run in the app's scope.
     */
    override fun onCleared() {
        val ui = transient.value
        val undoable = ui.toast?.undoable
        val expanded = ui.mealDetail?.expandedItem
        val mealId = ui.mealDetail?.mealId
        services.background.launch {
            undoable?.let { undoController.finalize(it) }
            if (mealId != null && expanded?.draftGrams != null) sheet.saveGrams(mealId, expanded.itemId, expanded.draftGrams)
        }
        super.onCleared()
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        val RETRYABLE = setOf(MealStatus.ERROR, MealStatus.QUEUED)

        fun joinWords(
            typed: String,
            spoken: String,
        ): String = listOf(typed, spoken.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    }
}
