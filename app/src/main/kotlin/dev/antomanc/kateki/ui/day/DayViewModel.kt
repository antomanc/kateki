package dev.antomanc.kateki.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.platform.DictationEvent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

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
    private val today: LocalDate get() = LocalDate.now(clock)
    private val date = MutableStateFlow(today)
    private val transient = MutableStateFlow(Transient())
    private val undoController = DayUndoController(repos.diary, repos.presets, repos.foodMemory)
    private val edits = DayEdits(repos, ids)
    private var dictationJob: Job? = null

    private val daySnapshot =
        date.flatMapLatest { day ->
            combine(
                repos.diary.meals(day),
                repos.diary.meals(day.minusDays(1)).map { prev -> prev.any { it.status == MealStatus.READY } },
                repos.dailyTargets.observe(day),
            ) { meals, hasPrev, targetOverride -> DaySnapshot(day, meals, hasPrev, targetOverride) }
        }

    val state: StateFlow<DayUiState> =
        combine(
            daySnapshot,
            repos.presets.presets,
            repos.settings.settings,
            transient,
        ) { snapshot, presets, settings, ui ->
            val meals = snapshot.meals.withDraft(ui.gramsDraft)
            val (dayTargets, dayKind) = settings.resolveDayTargets(snapshot.day, snapshot.targetOverride)
            DayUiState(
                date = snapshot.day,
                today = today,
                meals = meals.toImmutableList(),
                summary = NutritionCalculator.summary(meals, dayTargets),
                dayKind = dayKind,
                presets = presets.toImmutableList(),
                settings = settings,
                hasPreviousDayMeals = snapshot.hasPreviousDayMeals,
                draft = ui.draft,
                draftPhoto = ui.draftPhoto,
                isDictating = ui.isDictating,
                isLookingUpProduct = ui.isLookingUpProduct,
                selectedMealId = ui.selectedMealId,
                sheet = ui.sheet,
                expandedItemId = ui.expandedItemId,
                isRefining = ui.isRefining,
                toast = ui.toast,
                quickLog = ui.quickLog,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DayUiState.empty(today, initialSettings))

    private fun now(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    private fun toast(
        message: DayMessage,
        action: ToastAction? = null,
        undoable: Undoable? = null,
    ) {
        val finalized = undoController.rotate(undoable)
        if (finalized != null) viewModelScope.launch { undoController.recordFinalized(finalized) }
        transient.update { it.copy(toast = Toast(ids.next(), message, action)) }
    }

    private suspend fun openMeal(): Meal? {
        val mealId = (transient.value.sheet as? DaySheet.MealDetail)?.mealId ?: return null
        return repos.diary
            .meals(date.value)
            .first()
            .firstOrNull { it.id == mealId }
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
        val pending = Meal(ids.next(), now(), text, emptyList(), MealStatus.PENDING, photo = photo, input = input)
        viewModelScope.launch { report(services.estimator.submit(day, pending)) }
    }

    private fun report(outcome: EstimateOutcome) {
        when (outcome) {
            EstimateOutcome.Ready -> Unit
            EstimateOutcome.Queued -> toast(DayMessage.Queued)
            is EstimateOutcome.Failed -> failed(outcome.error)
        }
    }

    private fun failed(error: EstimationException) {
        val fixInSettings = error.reason == EstimationException.Reason.NOT_CONFIGURED || error.reason == EstimationException.Reason.AUTH
        toast(DayMessage.EstimateFailed(error.reason), if (fixInSettings) ToastAction.OPEN_SETTINGS else null)
    }

    override fun onDictate() {
        if (transient.value.isDictating) {
            services.dictation.stop()
            return
        }
        val typed = transient.value.draft.trim()
        transient.update { it.copy(isDictating = true) }
        dictationJob =
            viewModelScope.launch {
                try {
                    services.dictation.listen().collect { event ->
                        when (event) {
                            is DictationEvent.Partial -> transient.update { it.copy(draft = joinWords(typed, event.text)) }
                            is DictationEvent.Final -> transient.update { it.copy(draft = joinWords(typed, event.text)) }
                            is DictationEvent.Failed -> toast(DayMessage.DictationFailed(event.problem))
                        }
                    }
                } finally {
                    transient.update { it.copy(isDictating = false) }
                }
            }
    }

    override fun onDictationDenied() = toast(DayMessage.MicrophoneDenied)

    override fun onOpenCamera() = transient.update { it.copy(sheet = DaySheet.Camera) }

    override fun onPhotoTaken(uri: String) {
        val replaced = transient.value.draftPhoto
        transient.update { it.copy(draftPhoto = uri, sheet = if (it.sheet == DaySheet.Camera) null else it.sheet) }
        replaced?.let { viewModelScope.launch { services.photos.delete(it) } }
    }

    override fun onPhotoFailed() = toast(DayMessage.PhotoFailed)

    override fun onRemovePhoto() {
        val photo = transient.value.draftPhoto ?: return
        transient.update { it.copy(draftPhoto = null) }
        viewModelScope.launch { services.photos.delete(photo) }
    }

    override fun onCameraDenied() = toast(DayMessage.CameraDenied)

    override fun onBarcode(code: String) {
        val ui = transient.value
        if (ui.sheet != DaySheet.Camera || ui.isLookingUpProduct) return
        transient.update { it.copy(isLookingUpProduct = true) }
        viewModelScope.launch {
            when (val lookup = services.barcodes.product(code)) {
                is ProductLookup.Found -> logProduct(lookup.product)
                ProductLookup.NotFound -> toast(DayMessage.ProductNotFound)
                ProductLookup.Unavailable -> toast(DayMessage.ProductLookupFailed)
            }
            transient.update { it.copy(isLookingUpProduct = false) }
        }
    }

    private suspend fun logProduct(product: BrandedProduct) {
        val meal = edits.logProduct(product, date.value, now(), italian = language == Language.IT)
        if (meal == null) {
            toast(DayMessage.ProductNotFound)
            return
        }
        val itemId = meal.items.single().id
        transient.update { it.copy(sheet = DaySheet.MealDetail(meal.id), selectedMealId = meal.id, expandedItemId = itemId) }
    }

    override fun onMealClick(mealId: Long) {
        val stuck = state.value.meals.firstOrNull { it.id == mealId && it.input != null && it.status in RETRYABLE }
        if (stuck == null) {
            transient.update { it.copy(selectedMealId = mealId, sheet = DaySheet.MealDetail(mealId), expandedItemId = null) }
            return
        }
        val day = date.value
        viewModelScope.launch { report(services.estimator.retry(day, stuck)) }
    }

    override fun onDismissSheet() {
        transient.update { it.copy(sheet = null, selectedMealId = null, expandedItemId = null, isRefining = false, gramsDraft = null) }
    }

    override fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    ) {
        viewModelScope.launch {
            val option = edits.answerClarification(date.value, mealId, optionIndex) ?: return@launch
            toast(DayMessage.ClarificationAnswered(option.label))
        }
    }

    override fun onItemClick(itemId: Long) =
        transient.update { it.copy(expandedItemId = if (it.expandedItemId == itemId) null else itemId) }

    override fun onGramsChange(
        itemId: Long,
        grams: Int,
    ) {
        if (transient.value.sheet !is DaySheet.MealDetail) return
        transient.update { it.copy(gramsDraft = GramsDraft(itemId, grams)) }
    }

    override fun onGramsSettle(itemId: Long) {
        val mealId = (transient.value.sheet as? DaySheet.MealDetail)?.mealId ?: return
        val draft = transient.value.gramsDraft?.takeIf { it.itemId == itemId }
        viewModelScope.launch {
            if (draft != null) {
                repos.diary.updateMeal(date.value, mealId) { meal ->
                    meal.copy(items = meal.items.map { if (it.id == itemId) it.copy(grams = draft.grams.toDouble()) else it })
                }
                transient.update { if (it.gramsDraft == draft) it.copy(gramsDraft = null) else it }
            }
            val item = openMeal()?.items?.firstOrNull { it.id == itemId } ?: return@launch
            toast(DayMessage.GramsRemembered(item.grams.toInt(), item.name))
            learnItemGestures()
            repos.foodMemory.recordPortion(item)
        }
    }

    override fun onRemoveItem(itemId: Long) {
        val mealId = (transient.value.sheet as? DaySheet.MealDetail)?.mealId ?: return
        val day = date.value
        viewModelScope.launch {
            val removed = edits.removeItem(day, mealId, itemId) ?: return@launch
            transient.update { ui -> ui.copy(expandedItemId = ui.expandedItemId.takeUnless { id -> id == itemId }) }
            toast(DayMessage.ItemRemoved(removed.item.name), ToastAction.UNDO, removed)
            learnItemGestures()
        }
    }

    override fun onDeleteMeal(mealId: Long) {
        val day = date.value
        viewModelScope.launch {
            val meal =
                repos.diary
                    .meals(day)
                    .first()
                    .firstOrNull { it.id == mealId } ?: return@launch
            repos.diary.delete(day, mealId)
            transient.update { ui ->
                val open = (ui.sheet as? DaySheet.MealDetail)?.mealId == mealId
                ui.copy(
                    selectedMealId = ui.selectedMealId.takeUnless { it == mealId },
                    sheet = if (open) null else ui.sheet,
                    expandedItemId = if (open) null else ui.expandedItemId,
                )
            }
            toast(DayMessage.MealDeleted, ToastAction.UNDO, Undoable.MealDeletion(day, meal))
        }
    }

    override fun onToastAction() {
        val action = transient.value.toast?.action ?: return
        when (action) {
            ToastAction.UNDO -> {
                transient.update { it.copy(toast = null) }
                viewModelScope.launch { undoController.undo() }
            }

            // The screen switches to the settings tab; here the toast just goes.
            ToastAction.OPEN_SETTINGS -> {
                transient.update { it.copy(toast = null, selectedMealId = null) }
            }
        }
    }

    override fun onSaveAsPreset() {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            edits.saveAsPreset(meal)
            toast(DayMessage.SavedAsPreset)
        }
    }

    override fun onRepeatMeal() {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val day = today
            val copy = edits.repeat(meal, day, now())
            date.value = day
            transient.update { it.copy(sheet = null, selectedMealId = copy.id, expandedItemId = null) }
            toast(DayMessage.Repeated, ToastAction.UNDO, Undoable.Repeat(day, copy.id))
        }
    }

    override fun onSplitMeal(share: Double) {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val day = date.value
            val (kept, preset) = edits.split(meal, day, share)
            transient.update { it.copy(expandedItemId = null) }
            toast(DayMessage.Split(NutritionCalculator.mealTotals(kept.items).kcal), ToastAction.UNDO, Undoable.Split(day, meal, preset.id))
        }
    }

    override fun onUpdateMealTime(time: LocalTime) {
        val mealId = (transient.value.sheet as? DaySheet.MealDetail)?.mealId ?: return
        val normalized = time.truncatedTo(ChronoUnit.MINUTES)
        viewModelScope.launch {
            repos.diary.updateMeal(date.value, mealId) { it.copy(time = normalized) }
            toast(DayMessage.TimeUpdated(normalized))
        }
    }

    override fun onRefine(instruction: String) {
        val text = instruction.trim()
        if (text.isEmpty() || transient.value.isRefining) return
        transient.update { it.copy(isRefining = true) }
        viewModelScope.launch {
            val meal = openMeal()
            if (meal != null) {
                val diet =
                    repos.settings.settings
                        .first()
                        .diet
                try {
                    val refined = services.engine.refine(meal, text, diet)
                    repos.diary.updateMeal(date.value, meal.id) { it.copy(items = refined.items, clarification = null) }
                    toast(DayMessage.Refined)
                } catch (e: EstimationException) {
                    failed(e)
                }
            }
            transient.update { it.copy(isRefining = false) }
        }
    }

    override fun onQuickAdd(presetId: Long) {
        viewModelScope.launch {
            val preset = edits.addPreset(presetId, date.value, now()) ?: return@launch
            transient.update { it.copy(draft = "") }
            toast(DayMessage.PresetAdded(preset.name))
        }
    }

    override fun onDeletePreset(presetId: Long) {
        viewModelScope.launch {
            val preset =
                repos.presets.presets
                    .first()
                    .firstOrNull { it.id == presetId } ?: return@launch
            repos.presets.remove(presetId)
            toast(DayMessage.PresetDeleted(preset.name), ToastAction.UNDO, Undoable.PresetDeletion(preset))
        }
    }

    override fun onRenamePreset(
        presetId: Long,
        name: String,
    ) {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            repos.presets.rename(presetId, cleaned)
            toast(DayMessage.PresetRenamed(cleaned))
        }
    }

    override fun onPreviousDay() {
        date.update { it.minusDays(1) }
        transient.update { it.copy(selectedMealId = null, sheet = null) }
    }

    override fun onNextDay() {
        date.update { if (it < today) it.plusDays(1) else it }
        transient.update { it.copy(selectedMealId = null, sheet = null) }
    }

    override fun onJumpToToday() {
        if (date.value == today) return
        date.value = today
        transient.update { it.copy(selectedMealId = null, sheet = null) }
    }

    override fun onCopyPreviousDay() {
        val targetDay = date.value
        viewModelScope.launch {
            val created = edits.copyPreviousDay(targetDay)
            if (created.isNotEmpty()) toast(DayMessage.DayCopied, ToastAction.UNDO, Undoable.DayCopy(targetDay, created))
        }
    }

    override fun onCompleteOnboarding(openSettings: Boolean) {
        viewModelScope.launch { repos.settings.update { it.copy(onboardingDone = true) } }
    }

    override fun onQuickLog(request: QuickLog) {
        date.value = today
        transient.update {
            it.copy(sheet = null, selectedMealId = null, expandedItemId = null, isRefining = false, gramsDraft = null, quickLog = request)
        }
    }

    override fun onQuickLogHandled() = transient.update { it.copy(quickLog = null) }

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

    override fun onToastTimeout(toastId: Long) {
        transient.update { if (it.toast?.id == toastId) it.copy(toast = null) else it }
        if (transient.value.toast == null) {
            val finalized = undoController.rotate(null)
            if (finalized != null) viewModelScope.launch { undoController.recordFinalized(finalized) }
        }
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
