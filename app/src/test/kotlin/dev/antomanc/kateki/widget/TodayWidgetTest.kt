package dev.antomanc.kateki.widget

import android.content.Context
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "it")
class TodayWidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = UserSettings(ThemePreference.SUMI, DietPreferences(DietaryProfile.OMNIVORE))

    private fun meal(
        id: Long,
        kcalPer100g: Double,
        state: MealState =
            MealState.Ready(
                listOf(
                    MealItem(
                        id,
                        "k$id",
                        "Cibo",
                        100.0,
                        Nutrients(kcalPer100g, 10.0, 20.0, 5.0),
                        WeightState.AS_SERVED,
                        NutritionSource.USDA,
                    ),
                ),
            ),
    ) = Meal(
        id,
        LocalTime.NOON,
        "Pasto $id",
        state,
    )

    @Test
    fun `only estimated meals count and each one is a segment of the target`() {
        val state =
            TodayWidgetState.of(
                listOf(meal(1, 500.0), meal(2, 300.0, MealState.Queued(MealInput("pasto"))), meal(3, 200.0)),
                settings,
                Targets(2000, 100, 250, 70),
            )

        assertThat(state.summary.consumed.kcal).isEqualTo(700)
        assertThat(state.summary.remainingKcal).isEqualTo(1300)
        assertThat(state.segments).containsExactly(0.25f, 0.1f).inOrder()
        assertThat(state.theme).isEqualTo(ThemePreference.SUMI)
    }

    @Test
    fun `segments keep a visible minimum and stop where the bar ends`() {
        assertThat(segmentWidths(listOf(0.5f, 0.0001f, 0.8f), 200.dp)).containsExactly(100.dp, 2.dp, 92.dp).inOrder()
    }

    @Test
    fun `a 4x2 widget shows what is left, the macros and the three ways to log`() =
        runGlanceAppWidgetUnitTest {
            setContext(context)
            setAppWidgetSize(DpSize(320.dp, 120.dp))
            provideComposable { TodayWidgetContent(TodayWidgetState.Sample) }

            onNode(hasContentDescriptionEqualTo("1.352 kcal rimaste")).assertExists()
            onNode(hasContentDescriptionEqualTo("948 kcal mangiate su 2.300")).assertExists()
            onNode(hasContentDescriptionEqualTo("Proteine: 31 su 140 g")).assertExists()
            onNode(hasText(" 131")).assertExists()
            onNode(hasContentDescriptionEqualTo("Scrivi un pasto")).assertExists()
            onNode(hasContentDescriptionEqualTo("Detta un pasto")).assertExists()
            onNode(hasContentDescriptionEqualTo("Foto o codice a barre")).assertExists()
        }

    @Test
    fun `one narrow row keeps the hero, writing and the camera`() =
        runGlanceAppWidgetUnitTest {
            setContext(context)
            setAppWidgetSize(DpSize(260.dp, 56.dp))
            val over = TodayWidgetState.Sample.copy(summary = DaySummary(RoundedNutrients(2450, 150, 270, 80), Targets.DEFAULT, -150))
            provideComposable { TodayWidgetContent(over) }

            onNode(hasContentDescriptionEqualTo("150 kcal oltre")).assertExists()
            onNode(hasContentDescriptionEqualTo("Scrivi un pasto")).assertExists()
            onNode(hasContentDescriptionEqualTo("Foto o codice a barre")).assertExists()
            onNode(hasContentDescriptionEqualTo("Detta un pasto")).assertDoesNotExist()
            onNode(hasContentDescriptionEqualTo("Proteine: 150 su 140 g")).assertDoesNotExist()
        }
}
