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
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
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
    val selectedRows: ImmutableSet<SelectedRow> = persistentSetOf(),
    val inlineGramEdit: InlineGramEdit? = null,
    val quickMoveHourOpen: Boolean = false,
    val quickAddTime: LocalTime? = null,
    val quickAddBack: DayOverlay.QuickAdd? = null,
    val resumablePlate: ImmutableList<PlateEntry> = persistentListOf(),
    val resumeAnchor: Long? = null,
    val resumablePlateTime: LocalTime? = null,
) {
    val mealDetail: DayOverlay.MealDetail? get() = overlay as? DayOverlay.MealDetail

    fun withMealDetail(transform: (DayOverlay.MealDetail) -> DayOverlay.MealDetail): Transient =
        mealDetail?.let { copy(overlay = transform(it)) } ?: this

    val quickAdd: DayOverlay.QuickAdd? get() = overlay as? DayOverlay.QuickAdd

    fun withQuickAdd(transform: (DayOverlay.QuickAdd) -> DayOverlay.QuickAdd): Transient =
        quickAdd?.let { copy(overlay = transform(it)) } ?: this

    val planner: DayOverlay.MealPlanner? get() = overlay as? DayOverlay.MealPlanner

    fun withPlanner(transform: (DayOverlay.MealPlanner) -> DayOverlay.MealPlanner): Transient =
        planner?.let { copy(overlay = transform(it)) } ?: this

    val cameraTarget: CameraTarget? get() = (overlay as? DayOverlay.Camera)?.target

    val scanState: BarcodeScanState? get() = (overlay as? DayOverlay.Camera)?.scanState

    fun withScan(transform: (BarcodeScanState) -> BarcodeScanState): Transient =
        (overlay as? DayOverlay.Camera)?.let { copy(overlay = it.copy(scanState = transform(it.scanState))) } ?: this

    fun targetTimeOr(fallback: LocalTime): LocalTime =
        quickAdd?.targetTime
            ?: quickAddBack?.targetTime
            ?: (cameraTarget as? CameraTarget.QuickAdd)?.quickAdd?.targetTime
            ?: quickAddTime
            ?: fallback
}

/** The toast on screen and what its undo reverses; they appear and go together. */
internal data class ActiveToast(
    val toast: Toast,
    val undoable: Undoable? = null,
    val notice: dev.antomanc.kateki.core.data.sync.AgentNotice? = null,
)

/** The meals with the editor's unsaved grams in place, so totals follow the editor live. */
internal fun List<Meal>.withDraft(
    overlay: DayOverlay,
    inlineEdit: InlineGramEdit? = null,
): List<Meal> {
    val inlineGrams = inlineEdit?.draftGrams
    if (inlineEdit != null && inlineGrams != null) {
        return replaceItemGrams(inlineEdit.mealId, inlineEdit.itemId, inlineGrams)
    }
    val detail = overlay as? DayOverlay.MealDetail ?: return this
    val expanded = detail.expandedItem ?: return this
    val grams = expanded.draftGrams ?: return this
    val targetMealId = expanded.mealId.takeIf { it != 0L } ?: detail.anchorMealId
    return replaceItemGrams(targetMealId, expanded.itemId, grams, allowAnyMeal = expanded.mealId == 0L)
}

private fun List<Meal>.replaceItemGrams(
    targetMealId: Long,
    itemId: Long,
    grams: Double,
    allowAnyMeal: Boolean = false,
): List<Meal> =
    map { meal ->
        val matchesMeal = meal.id == targetMealId || allowAnyMeal
        if (!matchesMeal || meal.items.none { it.id == itemId }) {
            meal
        } else {
            meal.withItems(meal.items.map { if (it.id == itemId) it.copy(grams = grams) else it })
        }
    }

internal data class DaySnapshot(
    val day: LocalDate,
    val meals: List<Meal>,
    val hasPreviousDayMeals: Boolean,
    val loggedDates: Set<LocalDate>,
    val targets: DayTargets,
    val planDraft: MealPlanDraft?,
    val history: HistoryResults,
) {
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
    val rows = entries.withDraft(ui.overlay, ui.inlineGramEdit)
    val totals = if (rows === entries) summary else NutritionCalculator.summary(rows, targets.targets)
    val validIds = rows.flatMap { it.selectionRows() }.toHashSet()
    val activeSelection = ui.selectedRows.filterTo(LinkedHashSet()) { it in validIds }.toImmutableSet()
    val validInline =
        ui.inlineGramEdit?.takeIf { edit ->
            rows.any { meal -> meal.id == edit.mealId && meal.items.any { it.id == edit.itemId } }
        }
    return DayUiState(
        date = day,
        today = today,
        now = now,
        meals = rows.toImmutableList(),
        summary = totals,
        dayKind = targets.kind,
        presets = pantry.first,
        products = pantry.second,
        recentFoods = if (history.draft == ui.draft.ifBlank { "" }) history.items else persistentListOf(),
        searchingFoods =
            ui.draftPhoto == null && matches.profile != null &&
                (matches.searching || matches.text != ui.draft || matches.stateFilter != ui.quickAdd?.stateFilter),
        localBatch = matches.batch && matches.forDraft(ui, settings).isNotEmpty(),
        localResults = matches.forDraft(ui, settings),
        settings = settings,
        hasPreviousDayMeals = hasPreviousDayMeals,
        loggedDates = loggedDates.toImmutableSet(),
        draft = ui.draft,
        draftPhoto = ui.draftPhoto,
        composer = ui.composer,
        overlay = ui.overlay.withTargetSittings(transferTargetSittings),
        toast = ui.toast?.toast,
        updatedMeals =
            ui.toast
                ?.notice
                ?.changed
                .orEmpty()
                .toImmutableSet(),
        quickLog = ui.quickLog,
        plannerEntry = PlannerEntry.of(planDraft),
        dockTargetSitting = target(rows),
        selectedRows = activeSelection,
        inlineGramEdit = validInline,
        quickMoveHourOpen = ui.quickMoveHourOpen && activeSelection.isNotEmpty(),
        quickAddSession = ui.quickAdd ?: ui.quickAddBack,
        resumablePlate = ui.resumablePlate,
        resumablePlateTime = ui.resumablePlateTime,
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
