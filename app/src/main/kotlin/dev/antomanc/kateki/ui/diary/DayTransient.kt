package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.TodayMealSummary
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import java.time.LocalTime

/** UI-only state the repositories do not own. Each part is its own state machine. */
internal data class Transient(
    val draft: String = "",
    val draftPhoto: String? = null,
    val composer: ComposerState = ComposerState.Idle,
    val overlay: DayOverlay = DayOverlay.None(),
    val toast: ActiveToast? = null,
    val quickLog: QuickLog? = null,
    val dockTarget: DockTarget = DockTarget.Auto,
) {
    val mealDetail: DayOverlay.MealDetail? get() = overlay as? DayOverlay.MealDetail

    val sittingDetail: DayOverlay.SittingDetail? get() = overlay as? DayOverlay.SittingDetail

    /** Changes the open meal's sheet; does nothing while no meal is open. */
    fun withMealDetail(transform: (DayOverlay.MealDetail) -> DayOverlay.MealDetail): Transient =
        mealDetail?.let { copy(overlay = transform(it)) } ?: this

    /** Changes the open sitting's sheet; does nothing while no sitting is open. */
    fun withSittingDetail(transform: (DayOverlay.SittingDetail) -> DayOverlay.SittingDetail): Transient =
        sittingDetail?.let { copy(overlay = transform(it)) } ?: this

    val planner: DayOverlay.MealPlanner? get() = overlay as? DayOverlay.MealPlanner

    /** Changes the open planner; does nothing while it is closed. */
    fun withPlanner(transform: (DayOverlay.MealPlanner) -> DayOverlay.MealPlanner): Transient =
        planner?.let { copy(overlay = transform(it)) } ?: this

    /** Where the open camera's photo and products go; null while the camera is closed. */
    val cameraTarget: CameraTarget? get() = (overlay as? DayOverlay.Camera)?.target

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
    /** The meal plan saved for this day; only today ever has one. */
    val planDraft: MealPlanDraft?,
) {
    // Typing, dictating and clock ticks change the UI, not the underlying meals.
    val entries = meals.toImmutableList()
    val summary = NutritionCalculator.summary(entries, targets.targets)
}

/** Today as the planner sees it: its numbers, its meals, and the time a logged plan takes. */
internal class PlannerDay(
    val date: LocalDate,
    val summary: DaySummary,
    val meals: List<Meal>,
    val time: LocalTime,
) {
    val todayMeals: List<TodayMealSummary>
        get() = meals.filter { it.status == MealStatus.READY }.map { TodayMealSummary(it.title, it.totals) }
}

private const val CLOSER_HINT_AFTER_DAYS = 3

internal fun DaySnapshot.present(
    today: LocalDate,
    now: LocalTime,
    settings: UserSettings,
    pantry: Pair<ImmutableList<Preset>, ImmutableList<FoodMemory>>,
    ui: Transient,
    matches: ScaleMatches,
    transferTargetSittings: List<MealSitting>,
    target: (List<Meal>) -> MealSitting?,
): DayUiState {
    val rows = entries.withDraft(ui.overlay)
    val totals = if (rows === entries) summary else NutritionCalculator.summary(rows, targets.targets)
    return DayUiState(
        date = day,
        today = today,
        now = now,
        meals = rows.toImmutableList(),
        summary = totals,
        dayKind = targets.kind,
        presets = pantry.first,
        products = pantry.second,
        localResults = matches.forDraft(ui, settings),
        settings = settings,
        hasPreviousDayMeals = hasPreviousDayMeals,
        draft = ui.draft,
        draftPhoto = ui.draftPhoto,
        composer = ui.composer,
        overlay = ui.overlay.withTargetSittings(transferTargetSittings),
        toast = ui.toast?.toast,
        quickLog = ui.quickLog,
        plannerEntry = PlannerEntry.of(planDraft),
        showCloserHint = day == today && !settings.knowsMacroCloser && recentLoggedDays >= CLOSER_HINT_AFTER_DAYS,
        dockTargetSitting = target(rows),
    )
}

private fun DayOverlay.withTargetSittings(sittings: List<MealSitting>): DayOverlay {
    val transfer = this as? DayOverlay.MealTransfer ?: return this
    val targetDate = transfer.selectedDates.singleOrNull()
    val filtered =
        if (targetDate == null || transfer.subject !is TransferSubject.SingleItem) {
            emptyList()
        } else {
            sittings.filter { sitting ->
                sitting.readyMeals.isNotEmpty() &&
                    !(targetDate == transfer.subject.sourceDate && sitting.key == transfer.subject.sourceSittingKey)
            }
        }
    val validDestination =
        when (val dest = transfer.itemDestination) {
            ItemDestination.NewMeal -> {
                dest
            }

            is ItemDestination.ExistingSitting -> {
                val live = filtered.firstOrNull { it.key == dest.sittingKey }
                if (live != null) {
                    ItemDestination.ExistingSitting(live.key, live.primaryId, live.groupId, live.endTime)
                } else {
                    ItemDestination.NewMeal
                }
            }
        }
    return transfer.copy(
        itemDestination = validDestination,
        targetDaySittings = filtered.toImmutableList(),
    )
}
