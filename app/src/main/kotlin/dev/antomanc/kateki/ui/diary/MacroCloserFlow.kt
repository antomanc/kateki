package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.CloserSource
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MacroCloser
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/**
 * The macro closer ([DayOverlay.MacroCloser]): ranks ways to close the day's gap with
 * [MacroCloser], without the AI, and logs the one the user taps. A focus change replaces the
 * ranking under way; leaving the sheet cancels it, so a late result never reopens it. The closer
 * is for today only, and ranks again whenever the day's numbers change under the open sheet.
 */
internal class MacroCloserFlow(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val ids: IdSource,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    private val italian: Boolean,
) {
    private var job: Job? = null

    /** The day's numbers the open list was ranked against. */
    private var rankedFor: DaySummary? = null

    /** Opens on the macro furthest from its target, ranked against [summary]. */
    fun open(summary: DaySummary) = load(MacroCloser.defaultFocus(summary), summary)

    fun focus(
        focus: MacroFocus,
        summary: DaySummary,
    ) {
        val open = transient.value.overlay as? DayOverlay.MacroCloser ?: return
        if (open.focus != focus) load(focus, summary)
    }

    /** The day changed under the open sheet (a meal landed, the budget moved): rank again against [summary]. */
    fun refresh(summary: DaySummary) {
        val open = transient.value.overlay as? DayOverlay.MacroCloser ?: return
        if (summary != rankedFor) load(open.focus, summary)
    }

    private fun load(
        focus: MacroFocus,
        summary: DaySummary,
    ) {
        job?.cancel()
        rankedFor = summary
        val loading = DayOverlay.MacroCloser(focus)
        transient.update { it.copy(overlay = loading) }
        job =
            scope.launch {
                val diet =
                    repos.settings.settings
                        .first()
                        .diet.profile
                val presets = repos.presets.presets.first()
                val memories = repos.foodMemory.top(MEMORY_LIMIT)
                val keys = presets.flatMap { preset -> preset.items.map { it.foodKey } } + memories.map { it.dietKey }
                val suggestions =
                    MacroCloser.suggest(
                        summary = summary,
                        focus = focus,
                        diet = diet,
                        presets = presets,
                        memories = memories,
                        catalog = repos.catalog.staples(diet, focus),
                        diets = repos.catalog.dietClasses(keys.toSet()),
                        italian = italian,
                    )
                val ready = loading.copy(suggestions = CloserSuggestions.Ready(suggestions.toImmutableList()))
                transient.update { ui -> if (ui.overlay == loading) ui.copy(overlay = ready) else ui }
            }
    }

    /**
     * Logs the suggestion at [index] on [day] at [time] as a ready meal with fresh ids, closes the
     * sheet through [leave] with the new meal selected, and offers to undo it. A suggestion that
     * no longer fits the kcal left in [summary] is not logged: the list is ranked again instead.
     */
    fun log(
        index: Int,
        day: LocalDate,
        time: LocalTime,
        summary: DaySummary,
        leave: (DayOverlay) -> Unit,
    ) {
        val open = transient.value.overlay as? DayOverlay.MacroCloser ?: return
        val suggestion = (open.suggestions as? CloserSuggestions.Ready)?.items?.getOrNull(index) ?: return
        if (suggestion.totals.kcal > summary.remainingKcal) {
            load(open.focus, summary)
            return
        }
        val meal =
            Meal(
                id = ids.next(),
                time = time,
                title = suggestion.title,
                state = MealState.Ready(suggestion.items.map { it.copy(id = ids.next()) }),
            )
        leave(DayOverlay.None(selectedMealId = meal.id))
        scope.launch {
            repos.diary.upsert(day, meal)
            (suggestion.source as? CloserSource.PersonalPreset)?.let { repos.presets.recordUse(it.preset.id) }
            toaster.show(AppMessage.PresetAdded(suggestion.title), ToastAction.UNDO, Undoable.CloserAdd(day, meal.id))
        }
    }

    fun close() {
        job?.cancel()
        job = null
        rankedFor = null
    }

    private companion object {
        /** The user's most corrected foods the closer considers. */
        const val MEMORY_LIMIT = 30
    }
}
