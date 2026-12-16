package dev.antomanc.kateki.ui.trend

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.MetabolicEngine
import dev.antomanc.kateki.ui.format.LocalUnits
import dev.antomanc.kateki.ui.plan.HeightInput
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ImperialEntryTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun tappingLogBeforeKeyboardDoneSavesTheTypedPoundsInKilograms() {
        var saved = 0.0
        val snapshot = MetabolicEngine.analyze(LocalDate.now(), emptyList(), emptyMap(), { 2000 }, 2000)
        compose.setContent {
            CompositionLocalProvider(LocalUnits provides MeasurementUnits.forRegion("US")) {
                KatekiTheme(dark = false) {
                    var draft by remember { mutableDoubleStateOf(75.0) }
                    WeightHeaderAndRuler(snapshot, null, draft, { draft = it }, { saved = draft })
                }
            }
        }
        compose.onNodeWithTag("weight_value").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("160,5")
        compose.onNodeWithTag("trend_save_weight_button").performClick()
        compose.waitForIdle()
        assertThat(saved).isWithin(0.000001).of(160.5 * 0.45359237)
    }

    @Test
    fun feetAndInchesShareOneMetricValue() {
        var saved: Int? = null
        compose.setContent {
            CompositionLocalProvider(LocalUnits provides MeasurementUnits.forRegion("CA")) {
                KatekiTheme(dark = false) {
                    HeightInput(null, { saved = it })
                }
            }
        }
        val feet = compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("plan_feet")))
        val inches = compose.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("plan_inches")))
        feet.performTextReplacement("5")
        feet.performImeAction()
        inches.performTextReplacement("11")
        inches.performImeAction()
        compose.waitForIdle()
        assertThat(saved).isEqualTo(180)
    }
}
