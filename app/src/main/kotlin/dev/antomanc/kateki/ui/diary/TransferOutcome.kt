package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.data.DatedMeal
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.ui.shared.AppMessage
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime

internal data class TransferOutcome(
    val deleteIds: List<Long>,
    val upsertMeals: List<DatedMeal>,
    val message: AppMessage,
    val undoable: Undoable.Transfer,
)

internal fun copyMeal(
    subject: TransferSubject.SingleMeal,
    dates: List<LocalDate>,
    targetTime: LocalTime,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome {
    val upserts = dates.map { d -> DatedMeal(d, subject.meal.freshCopy(ids).copy(time = targetTime, groupId = null)) }
    return TransferOutcome(
        deleteIds = emptyList(),
        upsertMeals = upserts,
        message = if (dates.size == 1) AppMessage.CopiedToDay(dates.single(), today) else AppMessage.CopiedToDays(dates.size),
        undoable = Undoable.Transfer(upserts.map { it.meal.id }, emptyList()),
    )
}

internal suspend fun moveMeal(
    subject: TransferSubject.SingleMeal,
    targetDate: LocalDate,
    targetTime: LocalTime,
    diary: DiaryRepository,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    if (targetDate == subject.sourceDate) return null
    val sourceMeals = diary.meals(subject.sourceDate).first()
    val freshMeal = sourceMeals.firstOrNull { it.id == subject.meal.id } ?: return null
    if (freshMeal.status == MealStatus.PENDING) return null
    val upserts = mutableListOf<DatedMeal>()
    val restore = mutableListOf(DatedMeal(subject.sourceDate, freshMeal))
    demoteLonePartner(sourceMeals, freshMeal, subject.sourceDate, upserts, restore)
    val moved = freshMeal.freshMoveCopy(ids).copy(time = targetTime, groupId = null)
    upserts += DatedMeal(targetDate, moved)
    return TransferOutcome(
        deleteIds = listOf(freshMeal.id),
        upsertMeals = upserts,
        message = AppMessage.MovedToDay(targetDate, today),
        undoable = Undoable.Transfer(listOf(moved.id), restore),
    )
}

internal fun copySitting(
    subject: TransferSubject.Sitting,
    dates: List<LocalDate>,
    targetTime: LocalTime,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    val ready = subject.sitting.readyMeals
    if (ready.isEmpty()) return null
    val shifted = MealSittings.shiftTimes(ready, targetTime)
    val upserts =
        dates.flatMap { d ->
            val groupId = if (shifted.size > 1) "g-${ids.next()}" else null
            shifted.map { m -> DatedMeal(d, m.freshCopy(ids).copy(groupId = groupId)) }
        }
    return TransferOutcome(
        deleteIds = emptyList(),
        upsertMeals = upserts,
        message = if (dates.size == 1) AppMessage.CopiedToDay(dates.single(), today) else AppMessage.CopiedToDays(dates.size),
        undoable = Undoable.Transfer(upserts.map { it.meal.id }, emptyList()),
    )
}

internal suspend fun moveSitting(
    subject: TransferSubject.Sitting,
    targetDate: LocalDate,
    targetTime: LocalTime,
    diary: DiaryRepository,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    if (targetDate == subject.sourceDate) return null
    val members = subject.sitting.meals.map { it.id }
    val originals =
        diary
            .meals(subject.sourceDate)
            .first()
            .filter { it.id in members }
            .sortedBy { it.time }
    if (originals.isEmpty() || originals.any { it.status == MealStatus.PENDING }) return null
    val shifted = MealSittings.shiftTimes(originals, targetTime)
    val newGroupId = if (shifted.size > 1) "g-${ids.next()}" else null
    val upserts = shifted.map { m -> DatedMeal(targetDate, m.freshMoveCopy(ids).copy(groupId = newGroupId)) }
    return TransferOutcome(
        deleteIds = originals.map { it.id },
        upsertMeals = upserts,
        message = AppMessage.MovedToDay(targetDate, today),
        undoable = Undoable.Transfer(upserts.map { it.meal.id }, originals.map { DatedMeal(subject.sourceDate, it) }),
    )
}

internal suspend fun copyItem(
    subject: TransferSubject.SingleItem,
    dates: List<LocalDate>,
    targetTime: LocalTime,
    destination: ItemDestination,
    diary: DiaryRepository,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome {
    if (dates.size == 1 && destination is ItemDestination.ExistingSitting) {
        val targetDate = dates.single()
        val targetMeals = diary.meals(targetDate).first()
        val sitting =
            hourlySittings(targetMeals).let { sittings ->
                sittings.firstOrNull { it.key == destination.sittingKey }
                    ?: sittings.firstOrNull { s -> s.meals.any { it.id == destination.anchorMealId } }
            }
        if (sitting != null) {
            val upserts = mutableListOf<DatedMeal>()
            val restore = mutableListOf<DatedMeal>()
            val (groupId, effectiveTime) = joinTargetSitting(sitting, targetDate, ids, upserts, restore)
            val copyMeal = singleItemMeal(subject.item, effectiveTime, groupId, ids)
            upserts += DatedMeal(targetDate, copyMeal)
            return TransferOutcome(
                deleteIds = emptyList(),
                upsertMeals = upserts,
                message = AppMessage.CopiedToDay(targetDate, today),
                undoable = Undoable.Transfer(listOf(copyMeal.id), restore),
            )
        }
    }
    val upserts = dates.map { d -> DatedMeal(d, singleItemMeal(subject.item, targetTime, groupId = null, ids)) }
    return TransferOutcome(
        deleteIds = emptyList(),
        upsertMeals = upserts,
        message = if (dates.size == 1) AppMessage.CopiedToDay(dates.single(), today) else AppMessage.CopiedToDays(dates.size),
        undoable = Undoable.Transfer(upserts.map { it.meal.id }, emptyList()),
    )
}

internal suspend fun moveItem(
    subject: TransferSubject.SingleItem,
    targetDate: LocalDate,
    targetTime: LocalTime,
    destination: ItemDestination,
    diary: DiaryRepository,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    val sourceMeals = diary.meals(subject.sourceDate).first()
    val sourceMeal = sourceMeals.firstOrNull { it.id == subject.mealId } ?: return null
    val liveItem = sourceMeal.items.firstOrNull { it.id == subject.item.id } ?: return null
    val remaining = sourceMeal.items.filterNot { it.id == liveItem.id }
    val deleteIds = mutableListOf<Long>()
    val upserts = mutableListOf<DatedMeal>()
    val restore = mutableListOf(DatedMeal(subject.sourceDate, sourceMeal))
    if (remaining.isEmpty()) {
        deleteIds += sourceMeal.id
        demoteLonePartner(sourceMeals, sourceMeal, subject.sourceDate, upserts, restore)
    } else {
        upserts += DatedMeal(subject.sourceDate, sourceMeal.withItems(remaining))
    }
    val targetMeals = if (targetDate == subject.sourceDate) sourceMeals else diary.meals(targetDate).first()
    val sitting =
        (destination as? ItemDestination.ExistingSitting)?.let { dest ->
            val sittings = hourlySittings(targetMeals.filterNot { it.id in deleteIds })
            sittings.firstOrNull { it.key == dest.sittingKey }
                ?: sittings.firstOrNull { s -> s.meals.any { it.id == dest.anchorMealId } }
        }
    val (groupId, effectiveTime) =
        if (sitting != null) {
            joinTargetSitting(sitting, targetDate, ids, upserts, restore)
        } else {
            null to targetTime
        }
    val newMeal = singleItemMeal(liveItem, effectiveTime, groupId, ids)
    upserts += DatedMeal(targetDate, newMeal)
    val message =
        if (targetDate == subject.sourceDate) {
            AppMessage.MovedToTime(effectiveTime)
        } else {
            AppMessage.MovedToDay(targetDate, today)
        }
    return TransferOutcome(
        deleteIds = deleteIds,
        upsertMeals = upserts,
        message = message,
        undoable = Undoable.Transfer(listOf(newMeal.id), restore),
    )
}

internal fun copyBatch(
    subject: TransferSubject.MealBatch,
    dates: List<LocalDate>,
    targetTime: LocalTime,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    val ready = subject.meals.filter { it.status == MealStatus.READY }.sortedBy { it.time }
    if (ready.isEmpty()) return null
    val upserts =
        dates.flatMap { d ->
            ready.map { meal -> DatedMeal(d, meal.freshCopy(ids).copy(time = targetTime, groupId = null)) }
        }
    return TransferOutcome(
        deleteIds = emptyList(),
        upsertMeals = upserts,
        message = if (dates.size == 1) AppMessage.CopiedToDay(dates.single(), today) else AppMessage.CopiedToDays(dates.size),
        undoable = Undoable.Transfer(upserts.map { it.meal.id }, emptyList()),
    )
}

internal suspend fun moveBatch(
    subject: TransferSubject.MealBatch,
    targetDate: LocalDate,
    targetTime: LocalTime,
    diary: DiaryRepository,
    ids: IdSource,
    today: LocalDate,
): TransferOutcome? {
    val parts = subject.meals.associateBy { it.id }
    val idsToMove = parts.keys
    val sourceMeals = diary.meals(subject.sourceDate).first()
    val originals = sourceMeals.filter { it.id in idsToMove }.sortedBy { it.time }
    if (originals.isEmpty() || originals.any { it.status == MealStatus.PENDING }) return null
    val upserts = mutableListOf<DatedMeal>()
    val restore = originals.map { DatedMeal(subject.sourceDate, it) }.toMutableList()
    val remainingByGroup =
        sourceMeals
            .filterNot { it.id in idsToMove }
            .filter { !it.groupId.isNullOrBlank() }
            .groupBy { it.groupId }
    remainingByGroup.values.filter { it.size == 1 }.forEach { loneList ->
        val lone = loneList.single()
        if (originals.any { it.groupId == lone.groupId }) {
            restore += DatedMeal(subject.sourceDate, lone)
            upserts += DatedMeal(subject.sourceDate, lone.copy(groupId = null))
        }
    }
    val movedMeals =
        originals.map { meal ->
            val part = parts.getValue(meal.id)
            val rest = meal.remainder(part)
            if (rest != null) upserts += DatedMeal(subject.sourceDate, rest)
            DatedMeal(targetDate, part.freshMoveCopy(ids).copy(time = targetTime, groupId = null))
        }
    upserts += movedMeals
    val message =
        if (targetDate == subject.sourceDate) {
            AppMessage.MovedToTime(targetTime)
        } else {
            AppMessage.MovedToDay(targetDate, today)
        }
    return TransferOutcome(
        deleteIds = originals.filter { it.remainder(parts.getValue(it.id)) == null }.map { it.id },
        upsertMeals = upserts,
        message = message,
        undoable = Undoable.Transfer(movedMeals.map { it.meal.id }, restore),
    )
}

private fun joinTargetSitting(
    sitting: MealSitting,
    targetDate: LocalDate,
    ids: IdSource,
    upserts: MutableList<DatedMeal>,
    restore: MutableList<DatedMeal>,
): Pair<String, LocalTime> {
    val existingGroup = sitting.groupId
    if (existingGroup != null) return existingGroup to sitting.endTime
    val anchor = sitting.meals.first()
    val newGroup = "g-${ids.next()}"
    restore += DatedMeal(targetDate, anchor)
    upserts += DatedMeal(targetDate, anchor.copy(groupId = newGroup))
    return newGroup to sitting.endTime
}

private fun singleItemMeal(
    item: MealItem,
    time: LocalTime,
    groupId: String?,
    ids: IdSource,
): Meal =
    Meal(
        id = ids.next(),
        time = time,
        title = item.name,
        state = MealState.Ready(listOf(item.copy(id = ids.next()))),
        groupId = groupId,
    )

private fun demoteLonePartner(
    dayMeals: List<Meal>,
    removedMeal: Meal,
    day: LocalDate,
    upserts: MutableList<DatedMeal>,
    restore: MutableList<DatedMeal>,
) {
    val groupId = removedMeal.groupId ?: return
    val remaining = dayMeals.filter { it.id != removedMeal.id && it.groupId == groupId }
    if (remaining.size == 1) {
        val partner = remaining.single()
        restore += DatedMeal(day, partner)
        upserts += DatedMeal(day, partner.copy(groupId = null))
    }
}
