package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getAlignmentLinePosition
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Dp
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class PrimitivesTest {
    @get:Rule
    val compose = createComposeRule()

    private fun baselineGap(
        number: String,
        label: String,
    ): Dp {
        val numeral = compose.onNodeWithContentDescription(number)
        val text = compose.onNodeWithText(label)
        val numeralBaseline = numeral.getBoundsInRoot().top + numeral.getAlignmentLinePosition(FirstBaseline)
        val textBaseline = text.getBoundsInRoot().top + text.getAlignmentLinePosition(FirstBaseline)
        return numeralBaseline - textBaseline
    }

    @Test
    fun `odometer keeps its label on the baseline after rolling`() {
        var value by mutableIntStateOf(1352)
        compose.setContent {
            KatekiTheme(dark = false) {
                Row {
                    OdometerNumber(value, KatekiTheme.type.display, KatekiTheme.colors.ink, Modifier.alignByBaseline())
                    Text("kcal left", style = KatekiTheme.type.small, modifier = Modifier.alignByBaseline())
                }
            }
        }
        assertThat(abs(baselineGap("1,352", "kcal left").value)).isLessThan(1f)

        value = 1324
        compose.waitForIdle()

        assertThat(abs(baselineGap("1,324", "kcal left").value)).isLessThan(1f)
    }

    @Test
    fun `gram ruler settles on a 10 g step after a fling`() {
        var grams = 195
        var settled = false
        compose.setContent {
            KatekiTheme(dark = false) {
                GramRuler(
                    grams = 195,
                    onGramsChange = { grams = it },
                    onSettle = { settled = true },
                    accessibilityLabel = "Grams",
                    modifier = Modifier.testTag("ruler"),
                )
            }
        }

        compose.onNodeWithTag("ruler").performTouchInput { swipeLeft(startX = right - 8f, endX = centerX, durationMillis = 80) }
        compose.waitForIdle()

        assertThat(settled).isTrue()
        assertThat(grams).isGreaterThan(195)
        assertThat(grams % 10).isEqualTo(0)
    }
}
