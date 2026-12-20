package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private const val WEEK_DAYS = 7L
private const val SOURCE_CONTEXT_OFFSET_DAYS = 3L

/**
 * Coordinates the unified Copy / Move flow ([DayOverlay.MealTransfer]) across single meals,
 * multi-entry sittings, and single ingredients. All mutations execute atomically via
 * [dev.antomanc.kateki.core.data.DiaryRepository.replaceMeals] and stay on the viewed day with an Undo toast.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MealTransferEdits(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val portions: PortionWrites,
    private val ids: IdSource,
    private val clock: Clock,
    private val date: MutableStateFlow<LocalDate>,
    private val today: StateFlow<LocalDate>,
    private val uiState: () -> DayUiState,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
) : TransferActions {
    val targetDaySittings: Flow<List<MealSitting>> =
        transient
            .map { ui ->
                val open = ui.overlay as? DayOverlay.MealTransfer
                open?.takeIf { it.subject is TransferSubject.SingleItem }?.selectedDates?.singleOrNull()
            }.distinctUntilChanged()
            .flatMapLatest { targetDay ->
                if (targetDay == null) flowOf(emptyList()) else repos.diary.meals(targetDay).map(::hourlySittings)
            }

    private fun now(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    private fun editableDetail(): DayOverlay.MealDetail? = transient.value.mealDetail?.takeUnless { it.isRefining }

    override fun onOpenForOpen() {
        val detail = editableDetail() ?: return
        val sitting = uiState().sittingFor(detail) ?: return
        if (!sitting.isGroup) {
            onOpenForMeal(sitting.primaryId)
            return
        }
        val members = sitting.meals.map { it.id }
        val sourceDay = date.value
        scope.launch {
            portions.commitExpanded(detail)
            val freshMeals =
                repos.diary
                    .meals(sourceDay)
                    .first()
                    .filter { it.id in members }
            val freshSitting = if (freshMeals.size >= 2) hourlySittings(freshMeals).singleOrNull() ?: sitting else sitting
            if (freshSitting.readyMeals.isEmpty()) return@launch
            val latest = transient.value.mealDetail?.takeIf { it.sittingKey == detail.sittingKey && !it.isRefining } ?: return@launch
            openTransfer(
                TransferSubject.Sitting(
                    sitting = freshSitting,
                    canMove = freshSitting.meals.none { it.status == MealStatus.PENDING },
                    sourceDate = sourceDay,
                    returnTo = latest.copy(expandedItem = null, activePanel = MealPanel.None, expandedEntryMenuMealId = null),
                ),
            )
        }
    }

    override fun onOpenForMeal(mealId: Long) {
        val detail = editableDetail() ?: return
        val sourceDay = date.value
        val sourceSittingKey = uiState().sittingForMeal(mealId)?.key
        scope.launch {
            val meal = portions.savedMeal(mealId, detail) ?: return@launch
            val latest = transient.value.mealDetail?.takeIf { it.sittingKey == detail.sittingKey && !it.isRefining } ?: return@launch
            openTransfer(
                TransferSubject.SingleMeal(
                    meal = meal,
                    sourceDate = sourceDay,
                    sourceSittingKey = sourceSittingKey,
                    returnTo = latest.copy(expandedItem = null, activePanel = MealPanel.None, expandedEntryMenuMealId = null),
                ),
            )
        }
    }

    override fun onOpenForItem(
        mealId: Long,
        itemId: Long,
    ) {
        val detail = editableDetail() ?: return
        val sourceDay = date.value
        val sourceSittingKey = uiState().sittingForMeal(mealId)?.key
        scope.launch {
            val meal = portions.savedMeal(mealId, detail) ?: return@launch
            val item = meal.items.firstOrNull { it.id == itemId } ?: return@launch
            val latest = transient.value.mealDetail?.takeIf { it.sittingKey == detail.sittingKey && !it.isRefining } ?: return@launch
            openTransfer(
                TransferSubject.SingleItem(
                    mealId = meal.id,
                    mealTitle = meal.title,
                    item = item,
                    isLastItemInMeal = meal.items.size == 1,
                    sourceDate = sourceDay,
                    originalTime = meal.time.truncatedTo(ChronoUnit.MINUTES),
                    sourceSittingKey = sourceSittingKey,
                    returnTo = latest.copy(activePanel = MealPanel.None, expandedEntryMenuMealId = null),
                ),
            )
        }
    }

    override fun onOpenForMeals(mealIds: Set<Long>) {
        if (mealIds.isEmpty()) return
        val rows = transient.value.selectedRows
        val sourceDay = date.value
        scope.launch {
            val freshMeals =
                repos.diary
                    .meals(sourceDay)
                    .first()
                    .filter { it.id in mealIds }
                    .mapNotNull { if (rows.isEmpty()) it else it.selectedPart(rows) }
                    .sortedBy { it.time }
            if (freshMeals.isEmpty()) return@launch
            val subject =
                if (freshMeals.size == 1 && rows.isEmpty()) {
                    TransferSubject.SingleMeal(
                        meal = freshMeals.single(),
                        sourceDate = sourceDay,
                        sourceSittingKey = null,
                        returnTo = DayOverlay.None(),
                    )
                } else {
                    TransferSubject.MealBatch(
                        meals = freshMeals,
                        canMove = freshMeals.none { it.status == MealStatus.PENDING },
                        sourceDate = sourceDay,
                        returnTo = DayOverlay.None(),
                    )
                }
            transient.update { it.copy(selectedRows = persistentSetOf(), quickMoveHourOpen = false) }
            openTransfer(subject)
        }
    }

    private fun openTransfer(subject: TransferSubject) {
        val currentToday = today.value
        val isFromPast = subject.sourceDate.isBefore(currentToday)
        val initialDates = if (isFromPast) persistentSetOf(currentToday) else persistentSetOf()
        val initialTime = if (isFromPast) now() else subject.originalTime
        transient.update {
            it.copy(
                overlay =
                    DayOverlay.MealTransfer(
                        subject = subject,
                        mode = TransferMode.COPY,
                        selectedDates = initialDates,
                        targetTime = initialTime,
                        weekStart = initialWeekStart(subject.sourceDate, currentToday, TransferMode.COPY),
                    ),
            )
        }
    }

    override fun onBack() {
        val transfer = transient.value.overlay as? DayOverlay.MealTransfer ?: return
        transient.update { it.copy(overlay = transfer.subject.returnTo) }
    }

    override fun onModeChange(mode: TransferMode) {
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            val subject = transfer.subject
            if (transfer.mode == mode || (mode == TransferMode.MOVE && !canMoveSubject(subject))) return@update ui
            val currentToday = today.value
            val next =
                when (mode) {
                    TransferMode.MOVE -> {
                        transfer.copy(
                            mode = mode,
                            selectedDates = persistentSetOf(),
                            targetTime = subject.originalTime,
                            weekStart = initialWeekStart(subject.sourceDate, currentToday, TransferMode.MOVE),
                            itemDestination = ItemDestination.NewMeal,
                        )
                    }

                    TransferMode.COPY -> {
                        val copyPast = transfer.selectedDates.isEmpty() && subject.sourceDate.isBefore(currentToday)
                        transfer.copy(
                            mode = mode,
                            selectedDates = if (copyPast) persistentSetOf(currentToday) else transfer.selectedDates,
                            targetTime = if (copyPast) now() else transfer.targetTime,
                            weekStart = initialWeekStart(subject.sourceDate, currentToday, TransferMode.COPY),
                        )
                    }
                }
            ui.copy(overlay = next)
        }
    }

    private fun canMoveSubject(subject: TransferSubject): Boolean =
        when (subject) {
            is TransferSubject.Sitting -> subject.canMove
            is TransferSubject.MealBatch -> subject.canMove
            is TransferSubject.SingleMeal, is TransferSubject.SingleItem -> true
        }

    override fun onToggleDate(date: LocalDate) {
        val maxDate = today.value.plusDays(DayUiState.MAX_FUTURE_DAYS)
        if (date.isAfter(maxDate)) return
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            val subject = transfer.subject
            val allowsSameDayMove = subject is TransferSubject.SingleItem || subject is TransferSubject.MealBatch
            if (transfer.mode == TransferMode.MOVE && !allowsSameDayMove && date == subject.sourceDate) {
                return@update ui
            }
            val nextDates =
                when (transfer.mode) {
                    TransferMode.MOVE -> {
                        if (date in transfer.selectedDates) persistentSetOf() else persistentSetOf(date)
                    }

                    TransferMode.COPY -> {
                        val updated = if (date in transfer.selectedDates) transfer.selectedDates - date else transfer.selectedDates + date
                        updated.toImmutableSet()
                    }
                }
            val keepDest = nextDates.size == 1 && nextDates == transfer.selectedDates
            val nextDestination = if (keepDest) transfer.itemDestination else ItemDestination.NewMeal
            ui.copy(overlay = transfer.copy(selectedDates = nextDates, itemDestination = nextDestination))
        }
    }

    override fun onPreviousWeek() {
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            ui.copy(overlay = transfer.copy(weekStart = transfer.weekStart.minusDays(WEEK_DAYS)))
        }
    }

    override fun onNextWeek() {
        val maxWeekStart = today.value.plusDays(DayUiState.MAX_FUTURE_DAYS - (WEEK_DAYS - 1L))
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            val next = transfer.weekStart.plusDays(WEEK_DAYS).coerceAtMost(maxWeekStart)
            ui.copy(overlay = transfer.copy(weekStart = next))
        }
    }

    override fun onTimeChange(time: LocalTime) {
        val normalized = time.truncatedTo(ChronoUnit.MINUTES)
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            ui.copy(overlay = transfer.copy(targetTime = normalized))
        }
    }

    override fun onSelectItemDestination(destination: ItemDestination) {
        transient.update { ui ->
            val transfer = ui.overlay as? DayOverlay.MealTransfer ?: return@update ui
            ui.copy(overlay = transfer.copy(itemDestination = destination))
        }
    }

    override fun onConfirm() {
        var captured: DayOverlay.MealTransfer? = null
        transient.update { ui ->
            captured = null
            val transfer = ui.overlay as? DayOverlay.MealTransfer
            if (transfer != null && transfer.selectedDates.isNotEmpty()) {
                captured = transfer
                ui.copy(overlay = DayOverlay.None())
            } else {
                ui
            }
        }
        val transfer = captured ?: return
        scope.launch { execute(transfer) }
    }

    private suspend fun execute(transfer: DayOverlay.MealTransfer) {
        val outcome = buildTransferOutcome(transfer) ?: return
        repos.diary.replaceMeals(outcome.deleteIds, outcome.upsertMeals)
        toaster.show(outcome.message, ToastAction.UNDO, outcome.undoable)
    }

    private suspend fun buildTransferOutcome(transfer: DayOverlay.MealTransfer): TransferOutcome? =
        when (val subject = transfer.subject) {
            is TransferSubject.SingleMeal -> buildMealOutcome(subject, transfer)
            is TransferSubject.Sitting -> buildSittingOutcome(subject, transfer)
            is TransferSubject.SingleItem -> buildItemOutcome(subject, transfer)
            is TransferSubject.MealBatch -> buildBatchOutcome(subject, transfer)
        }

    private suspend fun buildMealOutcome(
        subject: TransferSubject.SingleMeal,
        transfer: DayOverlay.MealTransfer,
    ): TransferOutcome? =
        when (transfer.mode) {
            TransferMode.COPY -> {
                if (subject.meal.status ==
                    MealStatus.READY
                ) {
                    copyMeal(subject, transfer.selectedDates.sorted(), transfer.targetTime, ids, today.value)
                } else {
                    null
                }
            }

            TransferMode.MOVE -> {
                moveMeal(subject, transfer.selectedDates.single(), transfer.targetTime, repos.diary, ids, today.value)
            }
        }

    private suspend fun buildSittingOutcome(
        subject: TransferSubject.Sitting,
        transfer: DayOverlay.MealTransfer,
    ): TransferOutcome? =
        when (transfer.mode) {
            TransferMode.COPY -> copySitting(subject, transfer.selectedDates.sorted(), transfer.targetTime, ids, today.value)
            TransferMode.MOVE -> moveSitting(subject, transfer.selectedDates.single(), transfer.targetTime, repos.diary, ids, today.value)
        }

    private suspend fun buildItemOutcome(
        subject: TransferSubject.SingleItem,
        transfer: DayOverlay.MealTransfer,
    ): TransferOutcome? =
        when (transfer.mode) {
            TransferMode.COPY -> {
                copyItem(
                    subject,
                    transfer.selectedDates.sorted(),
                    transfer.targetTime,
                    transfer.itemDestination,
                    repos.diary,
                    ids,
                    today.value,
                )
            }

            TransferMode.MOVE -> {
                moveItem(
                    subject,
                    transfer.selectedDates.single(),
                    transfer.targetTime,
                    transfer.itemDestination,
                    repos.diary,
                    ids,
                    today.value,
                )
            }
        }

    private suspend fun buildBatchOutcome(
        subject: TransferSubject.MealBatch,
        transfer: DayOverlay.MealTransfer,
    ): TransferOutcome? =
        when (transfer.mode) {
            TransferMode.COPY -> copyBatch(subject, transfer.selectedDates.sorted(), transfer.targetTime, ids, today.value)
            TransferMode.MOVE -> moveBatch(subject, transfer.selectedDates.single(), transfer.targetTime, repos.diary, ids, today.value)
        }
}

private fun initialWeekStart(
    sourceDate: LocalDate,
    today: LocalDate,
    mode: TransferMode,
): LocalDate {
    val maxWeekStart = today.plusDays(DayUiState.MAX_FUTURE_DAYS - (WEEK_DAYS - 1L))
    val raw =
        when (mode) {
            TransferMode.COPY -> {
                today.minusDays(1)
            }

            TransferMode.MOVE -> {
                if (sourceDate.isBefore(today.minusDays(1))) {
                    sourceDate.minusDays(SOURCE_CONTEXT_OFFSET_DAYS)
                } else {
                    today.minusDays(1)
                }
            }
        }
    return raw.coerceAtMost(maxWeekStart)
}
