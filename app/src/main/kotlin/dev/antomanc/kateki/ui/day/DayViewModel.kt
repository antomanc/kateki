package dev.antomanc.kateki.ui.day

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Portions
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.DictationEvent
import dev.antomanc.kateki.platform.MealPhotos
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** UI-only state the repositories do not own. */
private data class Transient(
    val draft: String = "",
    val draftPhoto: String? = null,
    val isDictating: Boolean = false,
    val isLookingUpProduct: Boolean = false,
    val selectedMealId: Long? = null,
    val sheet: DaySheet? = null,
    val expandedItemId: Long? = null,
    val isRefining: Boolean = false,
    val toast: Toast? = null,
    val gramsDraft: GramsDraft? = null,
    val quickLog: QuickLog? = null,
)

/** The ruler's value while it moves: shown live, saved once when the ruler settles. */
private data class GramsDraft(
    val itemId: Long,
    val grams: Int,
)

private fun List<Meal>.withDraft(draft: GramsDraft?): List<Meal> {
    if (draft == null) return this
    return map { meal ->
        if (meal.items.none { it.id == draft.itemId }) {
            meal
        } else {
            meal.copy(items = meal.items.map { if (it.id == draft.itemId) it.copy(grams = draft.grams.toDouble()) else it })
        }
    }
}

/** What the undo toast can still bring back. */
private sealed interface Undoable {
    data class ItemRemoval(
        val date: LocalDate,
        val mealId: Long,
        val index: Int,
        val item: MealItem,
    ) : Undoable

    data class MealDeletion(
        val date: LocalDate,
        val meal: Meal,
    ) : Undoable

    data class Repeat(
        val date: LocalDate,
        val mealId: Long,
    ) : Undoable

    data class Split(
        val date: LocalDate,
        val meal: Meal,
        val presetId: Long,
    ) : Undoable
}

@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModel(
    private val diary: DiaryRepository,
    private val presets: PresetRepository,
    private val settings: SettingsRepository,
    private val foodMemory: FoodMemoryRepository,
    private val engine: MealEstimationEngine,
    private val estimator: MealEstimator,
    private val ids: IdSource,
    private val clock: Clock,
    private val dictation: Dictation,
    private val barcodes: BarcodeLookup,
    private val photos: MealPhotos,
    private val language: Language,
    initialSettings: UserSettings,
) : ViewModel(),
    DayActions {
    private val today: LocalDate get() = LocalDate.now(clock)
    private val date = MutableStateFlow(today)
    private val transient = MutableStateFlow(Transient())
    private var pendingUndo: Undoable? = null
    private var dictationJob: Job? = null

    val state: StateFlow<DayUiState> =
        combine(
            date,
            date.flatMapLatest { diary.meals(it) },
            presets.presets,
            settings.settings,
            transient,
        ) { day, stored, presets, settings, ui ->
            val meals = stored.withDraft(ui.gramsDraft)
            DayUiState(
                date = day,
                today = today,
                meals = meals.toImmutableList(),
                summary = NutritionCalculator.summary(meals, settings.targets),
                presets = presets.toImmutableList(),
                settings = settings,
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
    ) {
        closeUndoWindow()
        transient.update { it.copy(toast = Toast(ids.next(), message, action)) }
    }

    /**
     * The undo toast is gone, so its change is final. A removed ingredient now teaches its
     * portion; a deleted meal teaches nothing (it was most likely logged by mistake).
     */
    private fun closeUndoWindow() {
        val undoable = pendingUndo ?: return
        pendingUndo = null
        if (undoable is Undoable.ItemRemoval) viewModelScope.launch { foodMemory.recordRemoval(undoable.item) }
    }

    private suspend fun openMeal(): Meal? {
        val open = transient.value.sheet as? DaySheet.MealDetail ?: return null
        return diary.meals(date.value).first().firstOrNull { it.id == open.mealId }
    }

    override fun onDraftChange(text: String) = transient.update { it.copy(draft = text) }

    /** Sends the draft: words, a photo, or both. A photo-only meal is titled by the engine. */
    override fun onSubmit() {
        val text = transient.value.draft.trim()
        val photo = transient.value.draftPhoto
        if (text.isEmpty() && photo == null) return
        dictationJob?.cancel()
        transient.update { it.copy(draft = "", draftPhoto = null) }
        val day = today
        date.value = day
        val input = MealInput(text, photoUri = photo)
        val pending = Meal(ids.next(), now(), text, emptyList(), MealStatus.PENDING, photo = photo, input = input)
        viewModelScope.launch { report(estimator.submit(day, pending)) }
    }

    /** A queued meal says so once; a failure says why, with the way to fix it when there is one. */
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

    /** Starts dictation, or ends it if it is running. Spoken words go after what was typed. */
    override fun onDictate() {
        if (transient.value.isDictating) {
            dictation.stop()
            return
        }
        val typed = transient.value.draft.trim()
        transient.update { it.copy(isDictating = true) }
        dictationJob =
            viewModelScope.launch {
                try {
                    dictation.listen().collect { event ->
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

    private fun joinWords(
        typed: String,
        spoken: String,
    ): String = listOf(typed, spoken.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    override fun onOpenCamera() = transient.update { it.copy(sheet = DaySheet.Camera) }

    /** A photo from the camera waits in the dock for an optional note (SPEC §3.3). */
    override fun onPhotoTaken(uri: String) {
        val replaced = transient.value.draftPhoto
        transient.update { it.copy(draftPhoto = uri, sheet = if (it.sheet == DaySheet.Camera) null else it.sheet) }
        replaced?.let { viewModelScope.launch { photos.delete(it) } }
    }

    override fun onPhotoFailed() = toast(DayMessage.PhotoFailed)

    override fun onRemovePhoto() {
        val photo = transient.value.draftPhoto ?: return
        transient.update { it.copy(draftPhoto = null) }
        viewModelScope.launch { photos.delete(photo) }
    }

    override fun onCameraDenied() = toast(DayMessage.CameraDenied)

    override fun onBarcode(code: String) {
        val ui = transient.value
        if (ui.sheet != DaySheet.Camera || ui.isLookingUpProduct) return
        transient.update { it.copy(isLookingUpProduct = true) }
        viewModelScope.launch {
            when (val lookup = barcodes.product(code)) {
                is ProductLookup.Found -> logProduct(lookup.product)
                ProductLookup.NotFound -> toast(DayMessage.ProductNotFound)
                ProductLookup.Unavailable -> toast(DayMessage.ProductLookupFailed)
            }
            transient.update { it.copy(isLookingUpProduct = false) }
        }
    }

    /** Logs the product at its declared serving (100 g without one) and opens it on the ruler. */
    private suspend fun logProduct(product: BrandedProduct) {
        val food = product.food
        val name = food.name(italian = language == Language.IT)
        val item =
            MealItem(
                id = ids.next(),
                foodKey = food.id,
                name = name,
                grams = product.servingGrams ?: DEFAULT_SERVING_GRAMS,
                per100g = food.per100g,
                weightState = food.weightState,
                source = food.source,
            )
        val checked = AtwaterValidator.validate(listOf(item)).items.singleOrNull()
        if (checked == null) {
            toast(DayMessage.ProductNotFound)
            return
        }
        val day = today
        date.value = day
        val meal = Meal(ids.next(), now(), name, listOf(checked), MealStatus.READY)
        diary.upsert(day, meal)
        transient.update { it.copy(sheet = DaySheet.MealDetail(meal.id), selectedMealId = meal.id, expandedItemId = checked.id) }
    }

    /** A failed or queued meal retries on tap (after the user fixed the provider or came back online); others open. */
    override fun onMealClick(mealId: Long) {
        val stuck =
            state.value.meals.firstOrNull { it.id == mealId && it.input != null && it.status in RETRYABLE }
        if (stuck == null) {
            transient.update { it.copy(selectedMealId = mealId, sheet = DaySheet.MealDetail(mealId), expandedItemId = null) }
            return
        }
        val day = date.value
        viewModelScope.launch { report(estimator.retry(day, stuck)) }
    }

    override fun onDismissSheet() =
        transient.update {
            it.copy(sheet = null, selectedMealId = null, expandedItemId = null, isRefining = false, gramsDraft = null)
        }

    override fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    ) {
        viewModelScope.launch {
            var chosen: ClarificationOption? = null
            diary.updateMeal(date.value, mealId) { meal ->
                val option = meal.clarification?.options?.getOrNull(optionIndex) ?: return@updateMeal meal
                chosen = option
                meal.copy(items = option.items, clarification = null)
            }
            chosen?.let { option ->
                toast(DayMessage.ClarificationAnswered(option.label))
                option.items.forEach { foodMemory.recordPortion(it) }
            }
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
                diary.updateMeal(date.value, mealId) { meal ->
                    meal.copy(items = meal.items.map { if (it.id == itemId) it.copy(grams = draft.grams.toDouble()) else it })
                }
                // A newer drag may have started meanwhile; only drop the draft that was saved.
                transient.update { if (it.gramsDraft == draft) it.copy(gramsDraft = null) else it }
            }
            val item = openMeal()?.items?.firstOrNull { it.id == itemId } ?: return@launch
            toast(DayMessage.GramsRemembered(item.grams.toInt(), item.name))
            learnItemGestures()
            foodMemory.recordPortion(item)
        }
    }

    /** The sheet's gesture hint has done its job once the user used a gesture. */
    private suspend fun learnItemGestures() {
        if (!settings.settings.first().knowsItemGestures) settings.update { it.copy(knowsItemGestures = true) }
    }

    override fun onRemoveItem(itemId: Long) {
        val mealId = (transient.value.sheet as? DaySheet.MealDetail)?.mealId ?: return
        val day = date.value
        viewModelScope.launch {
            var removed: Undoable.ItemRemoval? = null
            diary.updateMeal(day, mealId) { meal ->
                val index = meal.items.indexOfFirst { it.id == itemId }
                if (index < 0) return@updateMeal meal
                removed = Undoable.ItemRemoval(day, mealId, index, meal.items[index])
                meal.copy(items = meal.items.filterNot { it.id == itemId })
            }
            removed?.let {
                transient.update { ui -> ui.copy(expandedItemId = ui.expandedItemId.takeUnless { id -> id == itemId }) }
                toast(DayMessage.ItemRemoved(it.item.name), ToastAction.UNDO)
                pendingUndo = it
                learnItemGestures()
            }
        }
    }

    override fun onDeleteMeal(mealId: Long) {
        val day = date.value
        viewModelScope.launch {
            val meal = diary.meals(day).first().firstOrNull { it.id == mealId } ?: return@launch
            diary.delete(day, mealId)
            transient.update { ui ->
                val open = (ui.sheet as? DaySheet.MealDetail)?.mealId == mealId
                ui.copy(
                    selectedMealId = ui.selectedMealId.takeUnless { it == mealId },
                    sheet = if (open) null else ui.sheet,
                    expandedItemId = if (open) null else ui.expandedItemId,
                )
            }
            toast(DayMessage.MealDeleted, ToastAction.UNDO)
            pendingUndo = Undoable.MealDeletion(day, meal)
        }
    }

    override fun onToastAction() {
        when (transient.value.toast?.action) {
            ToastAction.UNDO -> undo()
            ToastAction.OPEN_SETTINGS -> transient.update { it.copy(toast = null, sheet = DaySheet.Settings, selectedMealId = null) }
            null -> Unit
        }
    }

    private fun undo() {
        val undoable = pendingUndo ?: return
        pendingUndo = null
        transient.update { it.copy(toast = null) }
        viewModelScope.launch {
            when (undoable) {
                is Undoable.ItemRemoval -> {
                    diary.updateMeal(undoable.date, undoable.mealId) { meal ->
                        val items = meal.items.toMutableList()
                        items.add(undoable.index.coerceAtMost(items.size), undoable.item)
                        meal.copy(items = items)
                    }
                }

                is Undoable.MealDeletion -> {
                    diary.upsert(undoable.date, undoable.meal)
                }

                is Undoable.Repeat -> {
                    diary.delete(undoable.date, undoable.mealId)
                }

                is Undoable.Split -> {
                    diary.upsert(undoable.date, undoable.meal)
                    presets.remove(undoable.presetId)
                }
            }
        }
    }

    override fun onSaveAsPreset() {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            presets.add(Preset(ids.next(), meal.title, meal.items.map { it.copy(id = ids.next()) }, meal.photo))
            toast(DayMessage.SavedAsPreset)
        }
    }

    override fun onRepeatMeal() {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val day = today
            val copy =
                meal.copy(
                    id = ids.next(),
                    time = now(),
                    items = meal.items.map { it.copy(id = ids.next()) },
                    status = MealStatus.READY,
                    clarification = null,
                )
            diary.upsert(day, copy)
            date.value = day
            transient.update { it.copy(sheet = null, selectedMealId = copy.id, expandedItemId = null) }
            toast(DayMessage.Repeated, ToastAction.UNDO)
            pendingUndo = Undoable.Repeat(day, copy.id)
        }
    }

    override fun onSplitMeal(share: Double) {
        viewModelScope.launch {
            val meal = openMeal() ?: return@launch
            val day = date.value
            val portion = Portions.scale(meal.items, share)
            val preset = Preset(ids.next(), meal.title, portion.map { it.copy(id = ids.next()) }, meal.photo)
            diary.updateMeal(day, meal.id) { it.copy(items = portion, clarification = null) }
            presets.add(preset)
            transient.update { it.copy(expandedItemId = null) }
            toast(DayMessage.Split(NutritionCalculator.mealTotals(portion).kcal), ToastAction.UNDO)
            pendingUndo = Undoable.Split(day, meal, preset.id)
        }
    }

    override fun onRefine(instruction: String) {
        val text = instruction.trim()
        if (text.isEmpty() || transient.value.isRefining) return
        transient.update { it.copy(isRefining = true) }
        viewModelScope.launch {
            val meal = openMeal()
            if (meal != null) {
                val diet = settings.settings.first().diet
                try {
                    val refined = engine.refine(meal, text, diet)
                    diary.updateMeal(date.value, meal.id) { it.copy(items = refined.items, clarification = null) }
                    toast(DayMessage.Refined)
                } catch (e: EstimationException) {
                    // The meal stays as it was; the toast says why, and the user can try again.
                    failed(e)
                }
            }
            transient.update { it.copy(isRefining = false) }
        }
    }

    override fun onQuickAdd(presetId: Long) {
        viewModelScope.launch {
            val preset = presets.presets.first().firstOrNull { it.id == presetId } ?: return@launch
            val day = today
            date.value = day
            val meal =
                Meal(
                    id = ids.next(),
                    time = now(),
                    title = preset.name,
                    items = preset.items.map { it.copy(id = ids.next()) },
                    status = MealStatus.READY,
                    photo = preset.photo,
                )
            diary.upsert(day, meal)
            presets.recordUse(preset.id)
            transient.update { it.copy(draft = "") }
            toast(DayMessage.PresetAdded(preset.name))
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

    override fun onQuickLog(request: QuickLog) {
        date.value = today
        transient.update {
            it.copy(sheet = null, selectedMealId = null, expandedItemId = null, isRefining = false, gramsDraft = null, quickLog = request)
        }
    }

    override fun onQuickLogHandled() = transient.update { it.copy(quickLog = null) }

    override fun onOpenSettings() = transient.update { it.copy(sheet = DaySheet.Settings) }

    override fun onThemeChange(theme: ThemePreference) = updateSettings { it.copy(theme = theme) }

    override fun onDietProfileChange(profile: DietaryProfile) = updateSettings { it.copy(diet = it.diet.copy(profile = profile)) }

    override fun onDietNotesChange(notes: String) =
        updateSettings { it.copy(diet = it.diet.copy(notes = notes.replace('\n', ' ').take(MAX_NOTES))) }

    override fun onTargetsChange(targets: Targets) = updateSettings { it.copy(targets = targets) }

    override fun onHealthConnectChange(enabled: Boolean) = updateSettings { it.copy(healthConnect = enabled) }

    override fun onToastTimeout(toastId: Long) {
        transient.update { if (it.toast?.id == toastId) it.copy(toast = null) else it }
        if (transient.value.toast == null) closeUndoWindow()
    }

    private fun updateSettings(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { settings.update(transform) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        val RETRYABLE = setOf(MealStatus.ERROR, MealStatus.QUEUED)
        const val MAX_NOTES = 120
        const val DEFAULT_SERVING_GRAMS = 100.0
    }
}
