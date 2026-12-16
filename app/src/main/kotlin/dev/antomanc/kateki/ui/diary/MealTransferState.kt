package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSitting
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Whether the cross-day transfer duplicates the subject or relocates it. */
enum class TransferMode { COPY, MOVE }

/**
 * What is being copied or moved across days: one whole meal, an entire multi-entry sitting, or
 * a single ingredient extracted from a meal.
 */
@Immutable
sealed interface TransferSubject {
    val sourceDate: LocalDate
    val originalTime: LocalTime
    val sourceSittingKey: String?
    val returnTo: DayOverlay

    data class SingleMeal(
        val meal: Meal,
        override val sourceDate: LocalDate,
        override val sourceSittingKey: String?,
        override val returnTo: DayOverlay,
    ) : TransferSubject {
        override val originalTime: LocalTime get() = meal.time.truncatedTo(ChronoUnit.MINUTES)
    }

    data class Sitting(
        val sitting: MealSitting,
        val canMove: Boolean,
        override val sourceDate: LocalDate,
        override val returnTo: DayOverlay,
    ) : TransferSubject {
        override val originalTime: LocalTime get() = sitting.startTime.truncatedTo(ChronoUnit.MINUTES)
        override val sourceSittingKey: String get() = sitting.key
    }

    data class SingleItem(
        val mealId: Long,
        val mealTitle: String,
        val item: MealItem,
        val isLastItemInMeal: Boolean,
        override val sourceDate: LocalDate,
        override val originalTime: LocalTime,
        override val sourceSittingKey: String?,
        override val returnTo: DayOverlay,
    ) : TransferSubject

    /** Multiple meals picked via timeline multi-select for batch copy or move. */
    data class MealBatch(
        val meals: List<Meal>,
        val canMove: Boolean,
        override val sourceDate: LocalDate,
        override val returnTo: DayOverlay = DayOverlay.None(),
    ) : TransferSubject {
        override val originalTime: LocalTime
            get() = meals.minOfOrNull { it.time.truncatedTo(ChronoUnit.MINUTES) } ?: LocalTime.NOON
        override val sourceSittingKey: String? get() = null
    }
}

/** Where a single copied/moved item lands on a single selected destination day. */
@Immutable
sealed interface ItemDestination {
    data object NewMeal : ItemDestination

    data class ExistingSitting(
        val sittingKey: String,
        val anchorMealId: Long,
        val groupId: String?,
        val time: LocalTime,
    ) : ItemDestination
}

/** Intents for the unified Copy / Move flow across meals, sittings, and single items. */
interface TransferActions {
    fun onOpenForOpen()

    fun onOpenForMeal(mealId: Long)

    fun onOpenForItem(
        mealId: Long,
        itemId: Long,
    )

    fun onOpenForMeals(mealIds: Set<Long>)

    fun onBack()

    fun onModeChange(mode: TransferMode)

    fun onToggleDate(date: LocalDate)

    fun onPreviousWeek()

    fun onNextWeek()

    fun onTimeChange(time: LocalTime)

    fun onSelectItemDestination(destination: ItemDestination)

    fun onConfirm()
}
