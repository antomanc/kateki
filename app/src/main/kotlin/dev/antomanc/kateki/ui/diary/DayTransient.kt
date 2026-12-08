package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.ui.shared.Toast
import java.time.LocalDate

/** UI-only state the repositories do not own. Each part is its own state machine. */
internal data class Transient(
    val draft: String = "",
    val draftPhoto: String? = null,
    val composer: ComposerState = ComposerState.Idle,
    val overlay: DayOverlay = DayOverlay.None(),
    val toast: ActiveToast? = null,
    val quickLog: QuickLog? = null,
) {
    val mealDetail: DayOverlay.MealDetail? get() = overlay as? DayOverlay.MealDetail

    /** Changes the open meal's sheet; does nothing while no meal is open. */
    fun withMealDetail(transform: (DayOverlay.MealDetail) -> DayOverlay.MealDetail): Transient =
        mealDetail?.let { copy(overlay = transform(it)) } ?: this

    /** The open camera's scan state; null while the camera is closed. */
    val scanState: BarcodeScanState? get() = (overlay as? DayOverlay.Camera)?.scanState

    /** Changes the camera's scan state; does nothing once the camera has closed. */
    fun withScan(transform: (BarcodeScanState) -> BarcodeScanState): Transient =
        (overlay as? DayOverlay.Camera)?.let { copy(overlay = it.copy(scanState = transform(it.scanState))) } ?: this
}

/** The toast on screen and what its undo reverses; they appear and go together. */
internal data class ActiveToast(
    val toast: Toast,
    val undoable: Undoable? = null,
)

/** The meals with the ruler's unsaved grams in place, so the totals follow the ruler live. */
internal fun List<Meal>.withDraft(overlay: DayOverlay): List<Meal> {
    val expanded = (overlay as? DayOverlay.MealDetail)?.expandedItem ?: return this
    val grams = expanded.draftGrams ?: return this
    return map { meal ->
        if (meal.items.none { it.id == expanded.itemId }) {
            meal
        } else {
            meal.withItems(meal.items.map { if (it.id == expanded.itemId) it.copy(grams = grams.toDouble()) else it })
        }
    }
}

internal data class DaySnapshot(
    val day: LocalDate,
    val meals: List<Meal>,
    val hasPreviousDayMeals: Boolean,
    val targets: DayTargets,
    /** Of the seven days before this one, how many have a logged meal. */
    val recentLoggedDays: Int,
)
