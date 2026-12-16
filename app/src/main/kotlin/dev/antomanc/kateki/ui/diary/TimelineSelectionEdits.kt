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
    ) {
        commitInlineEditIfNeeded()
        val normalized = targetTime.truncatedTo(ChronoUnit.MINUTES)
        val resumePlate = transient.value.resumablePlate
        val effectiveTime =
            if (resumePlate.isNotEmpty() && transient.value.resumablePlateTime != null && !focusInput) {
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
        leaveOverlay(DayOverlay.QuickAdd(targetTime = effectiveTime, focusInput = focusInput, plate = resumePlate))
    }

    override fun onQuickAddTimeChange(targetTime: LocalTime) {
        val normalized = targetTime.truncatedTo(ChronoUnit.MINUTES)
        transient.update { ui ->
            ui
                .copy(
                    quickAddTime = normalized,
                    quickAddBack = ui.quickAddBack?.copy(targetTime = normalized),
                ).withQuickAdd { it.copy(targetTime = normalized) }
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
                        qa.copy(plate = (qa.plate + entries).toImmutableList())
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
            ui
                .copy(
                    resumablePlate = persistentListOf(),
                    resumablePlateTime = null,
                    quickAddBack = ui.quickAddBack?.copy(plate = persistentListOf()),
                ).withQuickAdd { qa -> qa.copy(plate = persistentListOf()) }
        }
    }

    override fun onQuickAddCommitPlate() {
        val qa = transient.value.quickAdd ?: transient.value.quickAddBack ?: return
        if (qa.plate.isEmpty()) return
        val day = date.value
        val targetTime = qa.targetTime
        val entries = qa.plate
        transient.update {
            it.copy(
                draft = "",
                draftPhoto = null,
                quickAddTime = null,
                quickAddBack = null,
                resumablePlate = persistentListOf(),
                resumablePlateTime = null,
            )
        }
        val meals =
            entries.map { entry ->
                val item = entry.item.copy(id = ids.next())
                Meal(ids.next(), targetTime, item.name, MealState.Ready(listOf(item)))
            }
        leaveOverlay(DayOverlay.None(selectedMealId = meals.firstOrNull()?.id))
        scope.launch {
            repos.diary.replaceMeals(emptyList(), meals.map { DatedMeal(day, it) })
            val label =
                if (meals.size == 1) {
                    meals.single().title
                } else {
                    meals.joinToString(", ") { it.title }.take(MAX_TOAST_LABEL_CHARS)
                }
            toaster.show(
                AppMessage.PresetAdded(label),
                ToastAction.UNDO,
                Undoable.Transfer(meals.map { it.id }, emptyList()),
            )
        }
    }

    override fun onQuickAddLogSingle(item: MealItem) {
        val day = date.value
        val targetTime = transient.value.targetTimeOr(now())
        val mealId = ids.next()
        val readyItem = item.copy(id = ids.next())
        val meal = Meal(mealId, targetTime, readyItem.name, MealState.Ready(listOf(readyItem)))
        transient.update { it.copy(draft = "", draftPhoto = null, quickAddTime = null) }
        leaveOverlay(DayOverlay.None(selectedMealId = mealId))
        scope.launch {
            repos.diary.upsert(day, meal)
            toaster.show(AppMessage.PresetAdded(readyItem.name), ToastAction.UNDO, Undoable.DirectAdd(day, mealId))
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

    private companion object {
        const val MAX_TOAST_LABEL_CHARS = 36
    }
}
