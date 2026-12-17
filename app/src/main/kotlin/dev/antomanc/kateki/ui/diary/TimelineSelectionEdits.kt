package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.data.DatedMeal
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.QuickAddTelemetryMode
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private const val REPLACEMENT_LIMIT = 5
private const val MAX_PRESET_TITLES = 2

/**
 * Coordinates the hourly timeline's direct interactions: Quick-Add sessions pinned to an hour
 * with MacroFactor-style plate staging, 1-tap inline gram editing on the diary, and multi-select
 * bulk actions (move hour, transfer, save as usual, delete with undo).
 */
internal class TimelineSelectionEdits(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val portions: PortionWrites,
    private val ids: IdSource,
    private val date: MutableStateFlow<LocalDate>,
    private val now: () -> LocalTime,
    private val uiState: () -> DayUiState,
    private val transfer: TransferActions,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    private val leaveOverlay: (DayOverlay) -> Unit,
    private val italian: Boolean,
) : TimelineActions {
    fun commitInlineEditIfNeeded() {
        val edit = transient.value.inlineGramEdit ?: return
        transient.update { it.copy(inlineGramEdit = null) }
        val grams = edit.draftGrams ?: return
        scope.launch { portions.saveGrams(edit.mealId, edit.itemId, grams) }
    }

    override fun onOpenQuickAdd(
        targetTime: LocalTime,
        focusInput: Boolean,
        anchorId: Long?,
    ) {
        commitInlineEditIfNeeded()
        val normalized = targetTime.truncatedTo(ChronoUnit.MINUTES)
        val resumePlate = transient.value.resumablePlate
        val resumeAnchor = transient.value.resumeAnchor.takeIf { resumePlate.isNotEmpty() && !focusInput }
        val effectiveTime =
            if (transient.value.resumablePlateTime != null && !focusInput && anchorId == null) {
                transient.value.resumablePlateTime!!
            } else {
                normalized
            }
        transient.update {
            it.copy(
                selectedMealIds = persistentSetOf(),
                quickMoveHourOpen = false,
                quickAddTime = effectiveTime,
                quickAddBack = null,
                resumablePlate = persistentListOf(),
                resumablePlateTime = null,
            )
        }
        leaveOverlay(
            DayOverlay.QuickAdd(
                targetTime = effectiveTime,
                focusInput = focusInput,
                plate = resumePlate,
                anchorId =
                    anchorId ?: resumeAnchor,
            ),
        )
    }

    override fun onQuickAddTimeChange(targetTime: LocalTime) {
        val normalized = targetTime.truncatedTo(ChronoUnit.MINUTES)

        fun retime(qa: DayOverlay.QuickAdd) = if (normalized == qa.targetTime) qa else qa.copy(targetTime = normalized, anchorId = null)
        transient.update { ui ->
            ui.copy(quickAddTime = normalized, quickAddBack = ui.quickAddBack?.let(::retime)).withQuickAdd(::retime)
        }
    }

    override fun onQuickAddStateFilter(state: WeightState?) {
        transient.update { ui ->
            ui.withQuickAdd { it.copy(stateFilter = if (it.stateFilter == state) null else state) }
        }
    }

    override fun onCycleQuickAddTelemetry() {
        scope.launch {
            repos.settings.update { current ->
                val modes = QuickAddTelemetryMode.entries
                val next = modes[(modes.indexOf(current.diaryDisplay.quickAddTelemetry) + 1) % modes.size]
                current.copy(diaryDisplay = current.diaryDisplay.copy(quickAddTelemetry = next))
            }
        }
    }

    override fun onQuickAddStageItem(item: MealItem) = onQuickAddStageItems(listOf(item))

    override fun onQuickAddStageItems(items: List<MealItem>) {
        if (items.isEmpty()) return
        val entries = items.map { item -> PlateEntry(id = ids.next(), item = item.copy(id = ids.next())) }
        transient.update { ui ->
            when {
                ui.quickAdd != null -> {
                    ui.copy(draft = "").withQuickAdd { qa ->
                        qa.copy(plate = (qa.plate + entries).toImmutableList(), stateFilter = null)
                    }
                }

                ui.quickAddBack != null -> {
                    ui.copy(
                        quickAddBack = ui.quickAddBack.copy(plate = (ui.quickAddBack.plate + entries).toImmutableList()),
                    )
                }

                else -> {
                    ui
                }
            }
        }
    }

    override suspend fun plateAlternatives(text: String): List<MealItem> {
        val query = LocalFoodQuery.parse(text) ?: return emptyList()
        val profile = uiState().settings.diet.profile
        return repos.search
            ?.options(query, profile, null, italian)
            .orEmpty()
            .representatives()
            .take(REPLACEMENT_LIMIT)
    }

    override fun onReplacePlateItem(entryId: Long, item: MealItem) {
        fun replace(qa: DayOverlay.QuickAdd) =
            qa.copy(
                plate =
                    qa.plate
                        .map { entry ->
                            if (entry.id != entryId) {
                                entry
                            } else {
                                entry.copy(item = item.copy(id = entry.item.id, grams = entry.item.grams))
                            }
                        }.toImmutableList(),
            )
        transient.update { ui -> ui.copy(quickAddBack = ui.quickAddBack?.let(::replace)).withQuickAdd(::replace) }
    }

    override fun onPreferFood(query: String, key: String?) {
        val term = query.trim().lowercase()
        if (term.isBlank()) return
        scope.launch {
            repos.settings.update { settings ->
                val updated = if (key == null) settings.preferredFoods - term else settings.preferredFoods + (term to key)
                settings.copy(preferredFoods = updated)
            }
        }
    }

    override fun onPlateAnswer(estimateId: Long, option: Int) {
        fun answer(qa: DayOverlay.QuickAdd) = qa.copy(plate = qa.plate.answerEstimate(estimateId, option, ids))
        transient.update { ui -> ui.copy(quickAddBack = ui.quickAddBack?.let(::answer)).withQuickAdd(::answer) }
    }

    override fun onPlateGrams(entryId: Long, grams: Double) {
        fun adjust(qa: DayOverlay.QuickAdd) =
            qa.copy(
                plate =
                    qa.plate
                        .map {
                            if (it.id == entryId) it.copy(item = it.item.copy(grams = grams)) else it
                        }.toImmutableList(),
            )
        transient.update { ui -> ui.copy(quickAddBack = ui.quickAddBack?.let(::adjust)).withQuickAdd(::adjust) }
    }

    override fun onQuickAddRemoveStaged(entryId: Long) {
        transient.update { ui ->
            ui
                .copy(
                    quickAddBack =
                        ui.quickAddBack?.let { qa ->
                            qa.copy(plate = qa.plate.filterNot { it.id == entryId }.toImmutableList())
                        },
                ).withQuickAdd { qa ->
                    qa.copy(plate = qa.plate.filterNot { it.id == entryId }.toImmutableList())
                }
        }
    }

    override fun onQuickAddClearPlate() {
        transient.update { ui ->
            if (ui.quickAdd?.reviewId != null) return@update ui.withQuickAdd { it.copy(plate = persistentListOf()) }
            ui
                .copy(
                    resumablePlate = persistentListOf(),
                    resumablePlateTime = null,
                    quickAddBack = ui.quickAddBack?.copy(plate = persistentListOf()),
                ).withQuickAdd { qa -> qa.copy(plate = persistentListOf()) }
        }
    }

    private fun plateMeal(batch: List<PlateEntry>, targetTime: LocalTime, group: String?): Meal {
        val estimate = batch.first().estimate
        val items = batch.map { it.item }
        val ready = estimate?.state as? MealState.Ready
        val state =
            ready?.copy(items = items, clarification = null)
                ?: MealState.Ready(items)
        return Meal(ids.next(), targetTime, estimate?.title ?: items.first().name, state, photo = estimate?.photo, groupId = group)
    }

    private fun plateGroup(reviewed: Meal?, anchor: Meal?, count: Int): String? =
        reviewed?.groupId ?: anchor?.groupId ?: if (anchor != null || count > 1) "g-${ids.next()}" else null

    override fun onQuickAddCommitPlate() {
        val qa = transient.value.quickAdd ?: transient.value.quickAddBack ?: return
        if (qa.plate.isEmpty() || qa.estimateRequest != null) return
        val day = date.value
        val targetTime = qa.targetTime
        val entries = qa.plate
        val anchor = qa.anchorId?.let { id -> uiState().meals.find { it.id == id } }
        val grouped = entries.mealBatches()
        val reviewed = qa.reviewId?.let { id -> uiState().meals.find { it.id == id && it.state is MealState.Review } ?: return }
        val group = plateGroup(reviewed, anchor, grouped.size)
        transient.update {
            if (reviewed != null) return@update it.copy(quickAddBack = null)
            it.copy(
                draft = "",
                draftPhoto = null,
                quickAddTime = null,
                quickAddBack = null,
                resumablePlate = persistentListOf(),
                resumablePlateTime = null,
            )
        }
        val meals = grouped.map { plateMeal(it, targetTime, group) }
        val original = listOfNotNull(reviewed?.let { DatedMeal(day, it) })
        leaveOverlay(DayOverlay.None(selectedMealId = meals.firstOrNull()?.id))
        scope.launch {
            val promoted = anchor?.takeIf { it.groupId == null }?.let { DatedMeal(day, it) }
            val updates = listOfNotNull(promoted?.let { DatedMeal(day, it.meal.copy(groupId = group)) })
            repos.diary.replaceMeals(listOfNotNull(reviewed?.id), updates + meals.map { DatedMeal(day, it) })
            val label =
                if (meals.size == 1) {
                    meals.single().title
                } else {
                    meals.joinToString(", ") { it.title }.take(MAX_TOAST_LABEL_CHARS)
                }
            toaster.show(
                AppMessage.PresetAdded(label),
                ToastAction.UNDO,
                Undoable.Transfer(meals.map { it.id }, original + listOfNotNull(promoted)),
            )
        }
    }

    override fun onStartInlineGramEdit(
        mealId: Long,
        itemId: Long,
    ) {
        val current = transient.value.inlineGramEdit
        if (current != null && current.mealId == mealId && current.itemId == itemId) return
        commitInlineEditIfNeeded()
        transient.update {
            it.copy(
                selectedMealIds = persistentSetOf(),
                quickMoveHourOpen = false,
                inlineGramEdit = InlineGramEdit(mealId = mealId, itemId = itemId),
            )
        }
    }

    override fun onInlineGramChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    ) {
        transient.update { ui ->
            val current = ui.inlineGramEdit
            if (current != null && current.mealId == mealId && current.itemId == itemId) {
                ui.copy(inlineGramEdit = current.copy(draftGrams = grams))
            } else {
                ui
            }
        }
    }

    override fun onCommitInlineGramEdit(
        mealId: Long,
        itemId: Long,
    ) {
        val edit = transient.value.inlineGramEdit ?: return
        if (edit.mealId != mealId || edit.itemId != itemId) return
        transient.update { it.copy(inlineGramEdit = null) }
        val grams = edit.draftGrams ?: return
        scope.launch { portions.saveGrams(mealId, itemId, grams) }
    }

    override fun onCancelInlineGramEdit() {
        transient.update { it.copy(inlineGramEdit = null) }
    }

    override fun onToggleSelectMeal(mealId: Long) {
        commitInlineEditIfNeeded()
        transient.update { ui ->
            val next =
                if (mealId in ui.selectedMealIds) {
                    ui.selectedMealIds - mealId
                } else {
                    ui.selectedMealIds + mealId
                }
            ui.copy(
                selectedMealIds = next.toImmutableSet(),
                quickMoveHourOpen = ui.quickMoveHourOpen && next.isNotEmpty(),
            )
        }
    }

    override fun onToggleSelectHour(hour: Int) {
        commitInlineEditIfNeeded()
        val hourMealIds =
            uiState()
                .meals
                .filter { it.time.hour == hour && it.status != MealStatus.PENDING }
                .map { it.id }
                .toSet()
        if (hourMealIds.isEmpty()) return
        transient.update { ui ->
            val allSelected = hourMealIds.all { it in ui.selectedMealIds }
            val next = if (allSelected) ui.selectedMealIds - hourMealIds else ui.selectedMealIds + hourMealIds
            ui.copy(
                selectedMealIds = next.toImmutableSet(),
                quickMoveHourOpen = ui.quickMoveHourOpen && next.isNotEmpty(),
            )
        }
    }

    override fun onToggleSelectAll() {
        commitInlineEditIfNeeded()
        val allIds =
            uiState()
                .meals
                .filter { it.status != MealStatus.PENDING }
                .map { it.id }
                .toSet()
        if (allIds.isEmpty()) return
        transient.update { ui ->
            val next = if (ui.selectedMealIds.containsAll(allIds)) persistentSetOf() else allIds.toImmutableSet()
            ui.copy(selectedMealIds = next, quickMoveHourOpen = false)
        }
    }

    override fun onClearSelection() {
        transient.update { it.copy(selectedMealIds = persistentSetOf(), quickMoveHourOpen = false) }
    }

    override fun onToggleQuickMoveHour(open: Boolean) {
        transient.update { ui ->
            ui.copy(quickMoveHourOpen = open && ui.selectedMealIds.isNotEmpty())
        }
    }

    override fun onBulkMoveTime(targetTime: LocalTime) {
        val selected = transient.value.selectedMealIds
        if (selected.isEmpty()) return
        val normalized = targetTime.truncatedTo(ChronoUnit.MINUTES)
        val day = date.value
        transient.update { it.copy(selectedMealIds = persistentSetOf(), quickMoveHourOpen = false) }
        scope.launch {
            val dayMeals = repos.diary.meals(day).first()
            val targets = dayMeals.filter { it.id in selected && it.status != MealStatus.PENDING }
            if (targets.isEmpty()) return@launch
            val upserts = targets.map { DatedMeal(day, it.copy(time = normalized, groupId = null)) }
            val restore = targets.map { DatedMeal(day, it) }
            repos.diary.replaceMeals(emptyList(), upserts)
            toaster.show(AppMessage.MovedToTime(normalized), ToastAction.UNDO, Undoable.Transfer(emptyList(), restore))
        }
    }

    override fun onBulkOpenTransfer() {
        val selected = transient.value.selectedMealIds
        if (selected.isEmpty()) return
        transfer.onOpenForMeals(selected)
    }

    override fun onBulkSaveAsPreset() {
        val selected = transient.value.selectedMealIds
        if (selected.isEmpty()) return
        val day = date.value
        transient.update { it.copy(selectedMealIds = persistentSetOf(), quickMoveHourOpen = false) }
        scope.launch {
            val ready =
                repos.diary
                    .meals(day)
                    .first()
                    .filter { it.id in selected && it.status == MealStatus.READY }
                    .sortedBy { it.time }
            val items = ready.flatMap { it.items }
            if (items.isEmpty()) return@launch
            val titles =
                ready
                    .map { it.title.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
            val name =
                when {
                    titles.isEmpty() -> ready.first().time.toString()
                    titles.size <= MAX_PRESET_TITLES -> titles.joinToString(", ")
                    else -> titles.take(MAX_PRESET_TITLES).joinToString(", ") + "…"
                }
            val preset =
                Preset(
                    id = ids.next(),
                    name = name,
                    items = items.map { it.copy(id = ids.next()) },
                    photo = ready.firstNotNullOfOrNull { it.photo },
                )
            repos.presets.add(preset)
            toaster.show(AppMessage.SavedAsPreset, null, null)
        }
    }

    override fun onBulkDeleteSelected() {
        val selected = transient.value.selectedMealIds
        if (selected.isEmpty()) return
        val day = date.value
        transient.update { it.copy(selectedMealIds = persistentSetOf(), quickMoveHourOpen = false) }
        scope.launch {
            val dayMeals = repos.diary.meals(day).first()
            val toDelete = dayMeals.filter { it.id in selected && it.status != MealStatus.PENDING }
            if (toDelete.isEmpty()) return@launch
            val deleteIds = toDelete.map { it.id }
            val deletedSet = deleteIds.toSet()
            val demoted = mutableListOf<DatedMeal>()
            val restore = toDelete.map { DatedMeal(day, it) }.toMutableList()
            val remainingByGroup =
                dayMeals
                    .filterNot { it.id in deletedSet }
                    .filter { !it.groupId.isNullOrBlank() }
                    .groupBy { it.groupId }
            remainingByGroup.values.filter { it.size == 1 }.forEach { lone ->
                val meal = lone.single()
                if (toDelete.any { it.groupId == meal.groupId }) {
                    restore += DatedMeal(day, meal)
                    demoted += DatedMeal(day, meal.copy(groupId = null))
                }
            }
            repos.diary.replaceMeals(deleteIds, demoted)
            toaster.show(AppMessage.MealDeleted, ToastAction.UNDO, Undoable.Transfer(emptyList(), restore))
        }
    }

    override fun onOpenFoodEditor(
        mealId: Long,
        itemId: Long,
        focusQuantity: Boolean,
    ) {
        commitInlineEditIfNeeded()
        val sittingKey = uiState().sittingForMeal(mealId)?.key ?: "m:$mealId"
        transient.update { it.copy(selectedMealIds = persistentSetOf(), quickMoveHourOpen = false, quickAddBack = null) }
        leaveOverlay(DayOverlay.FoodEditor(FoodEditorMode.EditLogged(mealId, itemId, sittingKey, focusQuantity)))
    }

    override fun onOpenQuickAddFoodEditor(item: MealItem, plateEntryId: Long?) {
        val qa = transient.value.quickAdd ?: return
        transient.update { it.copy(quickAddBack = qa) }
        leaveOverlay(DayOverlay.FoodEditor(FoodEditorMode.AddToPlate(item, qa.targetTime, plateEntryId)))
    }

    override fun onCommitFoodEditor(grams: Double, time: LocalTime?) {
        val editor = transient.value.overlay as? DayOverlay.FoodEditor ?: return
        val safeGrams = grams.coerceAtLeast(1.0)
        when (val mode = editor.mode) {
            is FoodEditorMode.EditLogged -> {
                leaveOverlay(DayOverlay.None())
                scope.launch {
                    portions.saveGrams(mode.mealId, mode.itemId, safeGrams)
                    if (time != null) {
                        val normalized = time.truncatedTo(ChronoUnit.MINUTES)
                        val current =
                            repos.diary
                                .meals(date.value)
                                .first()
                                .firstOrNull { it.id == mode.mealId }
                        if (current != null && current.time != normalized) {
                            repos.diary.replaceMeals(emptyList(), listOf(DatedMeal(date.value, current.copy(time = normalized))))
                        }
                    }
                }
            }

            is FoodEditorMode.AddToPlate -> {
                val backQa = transient.value.quickAddBack
                if (backQa == null) {
                    leaveOverlay(DayOverlay.None())
                    return
                }
                val updatedTime = time?.truncatedTo(ChronoUnit.MINUTES) ?: backQa.targetTime
                val updatedPlate =
                    if (mode.plateEntryId != null) {
                        backQa.plate.map { entry ->
                            if (entry.id == mode.plateEntryId) {
                                entry.copy(item = entry.item.copy(grams = safeGrams))
                            } else {
                                entry
                            }
                        }
                    } else {
                        backQa.plate + PlateEntry(id = ids.next(), item = mode.item.copy(id = ids.next(), grams = safeGrams))
                    }
                val restored =
                    backQa.copy(
                        targetTime = updatedTime,
                        plate = updatedPlate.toImmutableList(),
                        stateFilter = null,
                    )
                transient.update {
                    it.copy(
                        draft = if (mode.plateEntryId == null) "" else it.draft,
                        quickAddTime = updatedTime,
                        quickAddBack = null,
                    )
                }
                leaveOverlay(restored)
            }
        }
    }

    override fun onSetFoodIconOverride(foodKey: String, iconId: String?) {
        if (foodKey.isBlank()) return
        scope.launch {
            repos.settings.update { current ->
                val nextMap =
                    if (iconId == null) {
                        current.diaryDisplay.iconOverrides - foodKey
                    } else {
                        current.diaryDisplay.iconOverrides + (foodKey to iconId)
                    }
                current.copy(diaryDisplay = current.diaryDisplay.copy(iconOverrides = nextMap))
            }
        }
    }

    private companion object {
        const val MAX_TOAST_LABEL_CHARS = 36
    }
}
