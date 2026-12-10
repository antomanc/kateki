package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.ToastAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The sitting a newly logged meal joined, plus what [Undoable.SittingJoin] needs to separate it. */
internal data class SittingAssignment(
    val groupId: String,
    val startTime: LocalTime,
    /** Time the new entry should take so explicitly attached additions stay chronologically coherent. */
    val entryTime: LocalTime,
    val promotedPartnerId: Long?,
    val previousPartnerGroupId: String?,
) {
    fun undoable(
        day: LocalDate,
        mealId: Long,
        previousGroupId: String? = null,
    ): Undoable.SittingJoin = Undoable.SittingJoin(day, mealId, previousGroupId, promotedPartnerId, previousPartnerGroupId)
}

/**
 * Coordinates peer-sitting actions: resolving which sitting a new submission joins, detaching or
 * joining entries, and saving, repeating or deleting a whole sitting. Keeps [DayViewModel] small.
 */
internal class SittingEdits(
    private val transient: MutableStateFlow<Transient>,
    private val repos: DayRepositories,
    private val ids: IdSource,
    private val clock: Clock,
    private val date: MutableStateFlow<LocalDate>,
    private val today: StateFlow<LocalDate>,
    private val uiState: () -> DayUiState,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    private val leaveOverlay: (DayOverlay) -> Unit,
) : SittingActions {
    private val claimMutex = Mutex()

    private fun now(): LocalTime = LocalTime.now(clock).truncatedTo(ChronoUnit.MINUTES)

    /** Which sitting the dock targets right now, if any. */
    fun dockTargetSitting(
        meals: List<Meal>,
        target: DockTarget,
        isToday: Boolean,
        now: LocalTime,
    ): MealSitting? =
        when (target) {
            DockTarget.Detached -> {
                null
            }

            DockTarget.Auto -> {
                if (isToday) MealSittings.autoJoinTarget(meals, now) else null
            }

            is DockTarget.Attached -> {
                val sittings = MealSittings.group(meals)
                sittings.firstOrNull { it.key == target.sittingKey }
                    ?: sittings.firstOrNull { sitting -> sitting.meals.any { it.id == target.anchorMealId } }
            }
        }

    /**
     * Resolves and prepares the [SittingAssignment] for a new meal on [day] at [now], promoting a
     * single-entry anchor meal to a shared `groupId` when needed. Serialized by [claimMutex] so
     * rapid back-to-back submits share one group instead of minting competing ids.
     */
    suspend fun claimTargetForNewMeal(
        day: LocalDate,
        isToday: Boolean,
        now: LocalTime,
    ): SittingAssignment? =
        claimMutex.withLock {
            val currentTarget = transient.value.dockTarget
            val meals = repos.diary.meals(day).first()
            val sitting = dockTargetSitting(meals, currentTarget, isToday, now)
            if (currentTarget != DockTarget.Auto) {
                transient.update { it.copy(dockTarget = DockTarget.Auto) }
            }
            sitting?.let { target ->
                val span = Duration.between(target.startTime, now).toMinutes()
                val live = isToday && span in 0..MealSittings.AUTO_JOIN_MAX_SPAN_MINUTES
                ensureGroup(day, target, entryTime = if (live) now else target.endTime)
            }
        }

    /** Ensures [sitting] has a shared `groupId`, promoting its sole meal when it was standalone. */
    private suspend fun ensureGroup(
        day: LocalDate,
        sitting: MealSitting,
        entryTime: LocalTime,
    ): SittingAssignment {
        val existing = sitting.groupId
        if (existing != null) {
            return SittingAssignment(existing, sitting.startTime, entryTime, promotedPartnerId = null, previousPartnerGroupId = null)
        }
        val anchor = sitting.meals.first()
        val groupId = "g-${ids.next()}"
        repos.diary.updateMeal(day, anchor.id) { it.copy(groupId = groupId) }
        return SittingAssignment(
            groupId,
            sitting.startTime,
            entryTime,
            promotedPartnerId = anchor.id,
            previousPartnerGroupId = anchor.groupId,
        )
    }

    /** Shows the "Added to HH:MM meal · Separate" toast for [assignment], when present. */
    fun notifyJoined(
        day: LocalDate,
        mealId: Long,
        assignment: SittingAssignment?,
    ) {
        if (assignment != null) {
            toaster.show(AppMessage.AddedToSitting(assignment.startTime), ToastAction.SEPARATE, assignment.undoable(day, mealId))
        }
    }

    override fun onSittingClick(sittingKey: String) = leaveOverlay(DayOverlay.SittingDetail(sittingKey))

    override fun onToggleSittingNutrients() {
        transient.update { ui -> ui.withSittingDetail { it.copy(showNutrients = !it.showNutrients) } }
    }

    /** Closes the sitting sheet, attaches the dock to [sittingKey], and requests input focus. */
    override fun onAddToSitting(sittingKey: String) {
        val sitting = uiState().sittings.firstOrNull { it.key == sittingKey } ?: return
        leaveOverlay(DayOverlay.None(selectedMealId = sitting.primaryId))
        transient.update {
            it.copy(
                dockTarget = DockTarget.Attached(sitting.key, sitting.primaryId),
                quickLog = QuickLog.WRITE,
            )
        }
    }

    override fun onDetachDockTarget() = transient.update { it.copy(dockTarget = DockTarget.Detached) }

    fun resetDockTarget() = transient.update { it.copy(dockTarget = DockTarget.Auto) }

    /** Detaches [mealId] from its sitting into a standalone meal, clearing a lone partner's group too. */
    override fun onDetachMeal(mealId: Long) {
        val day = date.value
        scope.launch {
            val meals = repos.diary.meals(day).first()
            val target = meals.firstOrNull { it.id == mealId } ?: return@launch
            val groupId = target.groupId ?: return@launch
            repos.diary.updateMeal(day, mealId) { it.copy(groupId = null) }
            val remaining = meals.filter { it.id != mealId && it.groupId == groupId }
            val demotedPartnerId =
                if (remaining.size == 1) {
                    val partner = remaining.single()
                    repos.diary.updateMeal(day, partner.id) { it.copy(groupId = null) }
                    partner.id
                } else {
                    null
                }
            if (transient.value.sittingDetail?.sittingKey == "g:$groupId" && remaining.size < 2) {
                leaveOverlay(DayOverlay.None(selectedMealId = mealId))
            }
            toaster.show(AppMessage.MealSeparated, ToastAction.UNDO, Undoable.SittingDetach(day, mealId, groupId, demotedPartnerId))
        }
    }

    /** Joins standalone [mealId] onto the immediately preceding sitting on the viewed day. */
    override fun onJoinPreviousSitting(mealId: Long) {
        val day = date.value
        scope.launch {
            val meals = repos.diary.meals(day).first()
            val sittings = MealSittings.group(meals)
            val previous = MealSittings.previousSittingFor(sittings, mealId) ?: return@launch
            val current = meals.firstOrNull { it.id == mealId } ?: return@launch
            val assignment = ensureGroup(day, previous, entryTime = current.time)
            repos.diary.updateMeal(day, mealId) { it.copy(groupId = assignment.groupId) }
            leaveOverlay(DayOverlay.SittingDetail("g:${assignment.groupId}"))
            toaster.show(
                AppMessage.MealJoined(assignment.startTime),
                ToastAction.UNDO,
                assignment.undoable(day, mealId, previousGroupId = current.groupId),
            )
        }
    }

    override fun onSaveSittingAsPreset() {
        val sitting = uiState().openSitting ?: return
        val items = sitting.allItems
        if (items.isEmpty()) return
        scope.launch {
            val preset =
                Preset(
                    id = ids.next(),
                    name = MealSittings.presetName(sitting),
                    items = items.map { it.copy(id = ids.next()) },
                    photo = sitting.firstPhoto,
                )
            repos.presets.add(preset)
            toaster.show(AppMessage.SavedAsPreset, null, null)
        }
    }

    override fun onRepeatSitting() {
        val sitting = uiState().openSitting ?: return
        val ready = sitting.readyMeals
        if (ready.isEmpty()) return
        val targetDay = if (date.value.isAfter(today.value)) date.value else today.value
        val time = now()
        scope.launch {
            val newGroupId = if (ready.size > 1) "g-${ids.next()}" else null
            val copies =
                ready.map { meal ->
                    meal.copy(
                        id = ids.next(),
                        time = time,
                        state = MealState.Ready(meal.items.map { it.copy(id = ids.next()) }, input = meal.input),
                        groupId = newGroupId,
                    )
                }
            copies.forEach { repos.diary.upsert(targetDay, it) }
            if (date.value != targetDay) resetDockTarget()
            leaveOverlay(DayOverlay.None(selectedMealId = copies.first().id))
            date.value = targetDay
            toaster.show(AppMessage.SittingRepeated, ToastAction.UNDO, Undoable.SittingRepeat(targetDay, copies.map { it.id }))
        }
    }

    override fun onDeleteSitting() {
        val sitting = uiState().openSitting ?: return
        val day = date.value
        scope.launch {
            val deleted = sitting.meals
            deleted.forEach { repos.diary.delete(day, it.id) }
            leaveOverlay(DayOverlay.None())
            toaster.show(AppMessage.SittingDeleted, ToastAction.UNDO, Undoable.SittingDeletion(day, deleted))
        }
    }

    /**
     * Closes the sitting sheet if deleting [deleted] left fewer than two entries in its group.
     * The lone peer keeps its `groupId` (collapsing visually to a standalone row) so undoing the
     * deletion re-forms the original sitting cleanly.
     */
    suspend fun cleanUpOrphan(
        day: LocalDate,
        deleted: Meal,
    ) {
        val groupId = deleted.groupId ?: return
        val remaining =
            repos.diary
                .meals(day)
                .first()
                .filter { it.groupId == groupId }
        if (remaining.size == 1 && transient.value.sittingDetail?.sittingKey == "g:$groupId") {
            leaveOverlay(DayOverlay.None())
        }
    }
}
