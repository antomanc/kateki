package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayUiState
import dev.antomanc.kateki.ui.diary.ExpandedItem
import dev.antomanc.kateki.ui.diary.ItemDestination
import dev.antomanc.kateki.ui.diary.MealPanel
import dev.antomanc.kateki.ui.diary.SittingPanel
import dev.antomanc.kateki.ui.diary.TransferMode
import dev.antomanc.kateki.ui.diary.TransferSubject
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

private const val COMPACT_QUAL = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED_QUAL = "it-w720dp-h840dp-xhdpi"

/** Golden images for the time-ruler editor and unified Copy / Move sheet across Washi & Sumi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DayTransferScreenshotTest : ScreenshotHarness() {
    private val sampleNow = LocalTime.of(16, 5)

    private fun mealTimeState() =
        state {
            copy(
                now = sampleNow,
                overlay = DayOverlay.MealDetail(pasta.id, activePanel = MealPanel.EditingTime),
            )
        }

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun mealTimeWashi() = capture("meal_time_360", dark = false, mealTimeState())

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun mealTimeSumi() = capture("meal_time_360", dark = true, mealTimeState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun mealTime720Washi() = capture("meal_time_720", dark = false, mealTimeState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun mealTime720Sumi() = capture("meal_time_720", dark = true, mealTimeState())

    private fun groupedLunchState(overlay: DayOverlay): DayUiState {
        val crackers =
            Meal(
                id = 910,
                time = LocalTime.of(13, 15),
                title = "Crackers integrali",
                state =
                    MealState.Ready(
                        listOf(
                            MealItem(
                                911,
                                "off_crackers",
                                "Crackers integrali",
                                30.0,
                                Nutrients(400.0, 11.0, 66.0, 10.0),
                                WeightState.AS_SERVED,
                                NutritionSource.OFF,
                            ),
                        ),
                    ),
                groupId = "lunch",
            )
        val apple =
            Meal(
                id = 920,
                time = LocalTime.of(13, 35),
                title = "Mela",
                state =
                    MealState.Ready(
                        listOf(
                            MealItem(
                                921,
                                "crea_apple",
                                "Mela con buccia",
                                150.0,
                                Nutrients(53.0, 0.3, 13.8, 0.2),
                                WeightState.RAW,
                                NutritionSource.CREA,
                            ),
                        ),
                    ),
                groupId = "lunch",
            )
        val grouped = listOf(demo[0], crackers, pasta.copy(groupId = "lunch"), apple, demo[3])
        return state(grouped) {
            copy(
                now = sampleNow,
                summary = NutritionCalculator.summary(grouped, summary.targets),
                overlay = overlay,
            )
        }
    }

    private fun sittingTimeState() =
        groupedLunchState(DayOverlay.SittingDetail("g:lunch", activePanel = SittingPanel.EditingTime))

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun sittingTimeWashi() = capture("sitting_time_360", dark = false, sittingTimeState())

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun sittingTimeSumi() = capture("sitting_time_360", dark = true, sittingTimeState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun sittingTime720Washi() = capture("sitting_time_720", dark = false, sittingTimeState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun sittingTime720Sumi() = capture("sitting_time_720", dark = true, sittingTimeState())

    private fun transferMealState() =
        state {
            copy(
                now = sampleNow,
                overlay =
                    DayOverlay.MealTransfer(
                        subject =
                            TransferSubject.SingleMeal(
                                meal = pasta,
                                sourceDate = today,
                                sourceSittingKey = null,
                                returnTo = DayOverlay.MealDetail(pasta.id),
                            ),
                        mode = TransferMode.COPY,
                        selectedDates = persistentSetOf(today.plusDays(1), today.plusDays(3)),
                        targetTime = pasta.time,
                        weekStart = today.minusDays(1),
                    ),
            )
        }

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun transferMealWashi() = capture("transfer_meal_360", dark = false, transferMealState())

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun transferMealSumi() = capture("transfer_meal_360", dark = true, transferMealState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun transferMeal720Washi() = capture("transfer_meal_720", dark = false, transferMealState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun transferMeal720Sumi() = capture("transfer_meal_720", dark = true, transferMealState())

    private fun transferItemState(): DayUiState {
        val base = groupedLunchState(DayOverlay.None())
        val targetSittings = MealSittings.group(base.meals).toImmutableList()
        val lunch = targetSittings.first { it.groupId == "lunch" }
        val item = pasta.items.first()
        return base.copy(
            overlay =
                DayOverlay.MealTransfer(
                    subject =
                        TransferSubject.SingleItem(
                            mealId = pasta.id,
                            mealTitle = pasta.title,
                            item = item,
                            isLastItemInMeal = false,
                            sourceDate = today,
                            originalTime = pasta.time,
                            sourceSittingKey = "g:lunch",
                            returnTo = DayOverlay.MealDetail(pasta.id, ExpandedItem(item.id)),
                        ),
                    mode = TransferMode.COPY,
                    selectedDates = persistentSetOf(today.plusDays(1)),
                    targetTime = pasta.time,
                    weekStart = today.minusDays(1),
                    itemDestination =
                        ItemDestination.ExistingSitting(
                            sittingKey = lunch.key,
                            anchorMealId = lunch.primaryId,
                            groupId = lunch.groupId,
                            time = lunch.endTime,
                        ),
                    targetDaySittings = targetSittings,
                ),
        )
    }

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun transferItemWashi() = capture("transfer_item_360", dark = false, transferItemState())

    @Test
    @Config(qualifiers = COMPACT_QUAL)
    fun transferItemSumi() = capture("transfer_item_360", dark = true, transferItemState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun transferItem720Washi() = capture("transfer_item_720", dark = false, transferItemState())

    @Test
    @Config(qualifiers = UNFOLDED_QUAL)
    fun transferItem720Sumi() = capture("transfer_item_720", dark = true, transferItemState())
}
