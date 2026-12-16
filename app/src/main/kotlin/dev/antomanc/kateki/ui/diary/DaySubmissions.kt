package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** Handles logging new meals from the draft (AI submit, 0-token local match, and usuals). */
internal class DaySubmissions(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val services: DayServices,
    private val edits: DayEdits,
    private val dock: DockDraft,
    private val sittingFlow: SittingEdits,
    private val ids: IdSource,
    private val date: MutableStateFlow<LocalDate>,
    private val today: MutableStateFlow<LocalDate>,
    private val now: () -> LocalTime,
    private val uiState: () -> DayUiState,
    private val scope: CoroutineScope,
    private val toaster: DayToasts,
    private val report: (EstimateOutcome, Boolean) -> Unit,
) {
    fun logLocal(
        text: String,
        item: MealItem,
    ) {
        val day = date.value
        val current = uiState()
        if (day != current.date || current.draft != text || item !in current.localResults) return
        val ui = transient.value
        if (ui.draft != text || ui.draftPhoto != null || ui.composer != ComposerState.Idle) return
        val inQuickAdd = ui.overlay is DayOverlay.QuickAdd
        val time = ui.targetTimeOr(now())
        val updated =
            ui.copy(
                draft = "",
                quickAddTime = if (inQuickAdd) null else ui.quickAddTime,
                overlay = if (inQuickAdd) DayOverlay.None() else ui.overlay,
            )
        if (!transient.compareAndSet(ui, updated)) return
        scope.launch {
            val joined = if (inQuickAdd) null else sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
            val ready = MealState.Ready(listOf(item.copy(id = ids.next())))
            val meal = Meal(ids.next(), joined?.entryTime ?: time, item.name, ready, groupId = joined?.groupId)
            repos.diary.upsert(day, meal)
            if (joined != null) {
                sittingFlow.notifyJoined(day, meal.id, joined)
            } else {
                toaster.show(AppMessage.PresetAdded(item.name), ToastAction.UNDO, Undoable.DirectAdd(day, meal.id))
            }
        }
    }

    fun submit() {
        val ui = transient.value
        val text = ui.draft.trim()
        val photo = ui.draftPhoto
        if (text.isEmpty() && photo == null) return
        dock.stopDictation()
        val fromQuickAdd = ui.overlay is DayOverlay.QuickAdd
        val time = ui.targetTimeOr(now())
        transient.update {
            it.copy(
                draft = "",
                draftPhoto = null,
                quickAddTime = if (fromQuickAdd) null else it.quickAddTime,
                overlay = if (fromQuickAdd) DayOverlay.None() else it.overlay,
            )
        }
        val day = date.value
        val input = MealInput(text, photoUri = photo)
        scope.launch {
            val assignment = if (fromQuickAdd) null else sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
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
            report(services.estimator.submit(day, pending), assignment != null)
        }
    }

    fun quickAddPreset(presetId: Long) {
        val day = date.value
        val ui = transient.value
        val fromQuickAdd = ui.overlay is DayOverlay.QuickAdd
        val time = ui.targetTimeOr(now())
        scope.launch {
            val (preset, meal, assignment) =
                edits.addPreset(presetId, day, time) {
                    if (fromQuickAdd) null else sittingFlow.claimTargetForNewMeal(day, day == today.value, time)
                }
                    ?: return@launch
            transient.update {
                it.copy(
                    draft = "",
                    quickAddTime = if (fromQuickAdd) null else it.quickAddTime,
                    overlay = if (fromQuickAdd) DayOverlay.None(selectedMealId = meal.id) else it.overlay,
                )
            }
            if (assignment != null) {
                sittingFlow.notifyJoined(day, meal.id, assignment)
            } else {
                toaster.show(AppMessage.PresetAdded(preset.name), null, null)
            }
        }
    }
}
