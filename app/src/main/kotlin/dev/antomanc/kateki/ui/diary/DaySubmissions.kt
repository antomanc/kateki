package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.estimation.EstimateOutcome
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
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
        if (LocalFoodQuery.parse(text)?.doseFor(item.foodKey) == null) {
            askForQuantity(ui, item, time)
            return
        }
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

    private fun askForQuantity(ui: Transient, item: MealItem, time: LocalTime) {
        val parent = ui.quickAdd ?: DayOverlay.QuickAdd(time)
        val editor = DayOverlay.FoodEditor(FoodEditorMode.AddToPlate(item, time))
        transient.compareAndSet(ui, ui.copy(quickAddBack = parent, overlay = editor, quickAddTime = time))
    }

    fun submit() {
        val ui = transient.value
        val text = ui.draft.trim()
        val photo = ui.draftPhoto
        if (text.isEmpty() && photo == null) return
        dock.stopDictation()
        if (ui.quickAdd != null) {
            preview(transient.value, MealInput(text, photoUri = photo))
            return
        }
        val time = ui.targetTimeOr(now())
        transient.update {
            it.copy(
                draft = "",
                draftPhoto = null,
            )
        }
        val day = date.value
        val input = MealInput(text, photoUri = photo)
        scope.launch {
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
            report(services.estimator.submit(day, pending), assignment != null)
        }
    }

    private var previewJob: kotlinx.coroutines.Job? = null

    fun changeDraft(text: String) {
        val ui = transient.value
        if (ui.draft == text) return
        if (ui.quickAdd?.estimateRequest != null) cancelPreview()
        transient.update { state ->
            val changed = state.copy(draft = text)
            if (text.isBlank()) changed.withQuickAdd { it.copy(stateFilter = null) } else changed
        }
    }

    fun cancelPreview() {
        previewJob?.cancel()
        previewJob = null
        transient.update { state -> state.withQuickAdd { it.copy(estimateRequest = null) } }
    }

    private fun preview(ui: Transient, input: MealInput) {
        val qa = ui.quickAdd ?: return
        if (qa.estimateRequest != null) return
        val request = ids.next()
        if (!transient.compareAndSet(ui, ui.withQuickAdd { it.copy(estimateRequest = request, offlineInput = null) })) return
        previewJob =
            scope.launch {
                val pending = Meal(request, qa.targetTime, ui.draft, MealState.Pending(input), photo = ui.draftPhoto)
                val (meal, outcome) = services.estimator.estimated(pending)
                val entries = meal.items.map { PlateEntry(ids.next(), it, meal) }
                val current = transient.value
                if (current.quickAdd?.estimateRequest != request) return@launch
                val valid = current.draft == ui.draft && current.draftPhoto == ui.draftPhoto
                val success = valid && entries.isNotEmpty()
                transient.update { state ->
                    val next = if (success) state.copy(draft = "", draftPhoto = null) else state
                    next.withQuickAdd {
                        it.copy(
                            estimateRequest = null,
                            offlineInput = input.takeIf { valid && outcome == EstimateOutcome.Queued },
                            plate =
                                if (success) {
                                    (
                                        it.plate +
                                            entries
                                    ).toImmutableList()
                                } else {
                                    it.plate
                                },
                        )
                    }
                }
                if (valid && !success) {
                    reportPreviewFailure(outcome)
                }
            }
    }

    private fun reportPreviewFailure(outcome: EstimateOutcome) {
        val failure =
            when (outcome) {
                EstimateOutcome.Queued -> EstimationException("Offline", EstimationErrorReason.OFFLINE)
                is EstimateOutcome.Failed -> outcome.error
                else -> EstimationException("Empty estimate")
            }
        report(EstimateOutcome.Failed(failure), false)
    }

    fun queuePreview() {
        val ui = transient.value
        val qa = ui.quickAdd ?: return
        val input = qa.offlineInput ?: return
        if (input.text != ui.draft.trim() || input.photoUri != ui.draftPhoto) return
        val day = date.value
        val pending = Meal(ids.next(), qa.targetTime, input.text, MealState.Pending(input), photo = input.photoUri)
        if (!transient.compareAndSet(ui, ui.copy(draft = "", draftPhoto = null).withQuickAdd { it.copy(offlineInput = null) })) return
        scope.launch {
            services.estimator.enqueue(day, pending)
            report(EstimateOutcome.Queued, false)
        }
    }

    fun refinePlate(estimateId: Long, instruction: String) {
        val ui = transient.value
        val qa = ui.quickAdd ?: return
        val batch = qa.plate.filter { it.estimate?.id == estimateId }
        val original = batch.firstOrNull()?.estimate ?: return
        if (qa.estimateRequest != null || instruction.isBlank()) return
        val request = ids.next()
        if (!transient.compareAndSet(ui, ui.withQuickAdd { it.copy(estimateRequest = request) })) return
        previewJob =
            scope.launch {
                try {
                    val current = original.markReady(batch.map { it.item })
                    val result = services.engine.refine(current, instruction, uiState().settings.diet)
                    if (result.items.isEmpty()) throw EstimationException("Empty correction")
                    val revised = current.markReady(result.items, result.clarification)
                    val entries = result.items.map { PlateEntry(ids.next(), it, revised) }
                    transient.update { state ->
                        state.withQuickAdd { active ->
                            if (active.estimateRequest != request || active.plate != qa.plate) {
                                active
                            } else {
                                active.copy(
                                    plate =
                                        active.plate
                                            .flatMap { entry ->
                                                when {
                                                    entry == batch.first() -> entries
                                                    entry.estimate?.id == estimateId -> emptyList()
                                                    else -> listOf(entry)
                                                }
                                            }.toImmutableList(),
                                )
                            }
                        }
                    }
                } catch (error: EstimationException) {
                    report(EstimateOutcome.Failed(error), false)
                } finally {
                    transient.update { state ->
                        state.withQuickAdd {
                            if (it.estimateRequest ==
                                request
                            ) {
                                it.copy(estimateRequest = null)
                            } else {
                                it
                            }
                        }
                    }
                }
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
