package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getAlignmentLinePosition
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime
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

    @Test
    fun `slow drag keeps a scanned portion at 125 g when the displayed grams update`() {
        var grams by mutableIntStateOf(115)
        var savedGrams = 0
        var tenGramsPx = 0f
        var touchSlop = 0f
        val changes = mutableListOf<Int>()
        compose.setContent {
            tenGramsPx = with(LocalDensity.current) { 60.dp.toPx() }
            touchSlop = LocalViewConfiguration.current.touchSlop
            KatekiTheme(dark = false) {
                GramRuler(
                    grams = grams,
                    onGramsChange = {
                        grams = it
                        changes += it
                    },
                    onSettle = { savedGrams = grams },
                    accessibilityLabel = "Grams",
                    modifier = Modifier.testTag("ruler"),
                )
            }
        }

        val ruler = compose.onNodeWithTag("ruler")
        ruler.performTouchInput {
            down(center)
            moveBy(Offset(-touchSlop - tenGramsPx / 2, 0f), delayMillis = 200)
        }
        compose.runOnIdle { assertThat(grams).isEqualTo(120) }
        ruler.performTouchInput {
            moveBy(Offset(-tenGramsPx / 2, 0f), delayMillis = 200)
            advanceEventTime(200)
            up()
        }

        compose.runOnIdle {
            assertThat(grams).isEqualTo(125)
            assertThat(savedGrams).isEqualTo(125)
            assertThat(changes).isInOrder()
        }
    }

    @Test
    fun `gram ruler snaps adaptively for fine mode, medium weights and large weights`() {
        assertThat(adaptiveSnap(12.4f, fineMode = true)).isEqualTo(12f)
        assertThat(adaptiveSnap(87.6f, fineMode = true)).isEqualTo(88f)
        assertThat(adaptiveSnap(14.3f, fineMode = false)).isEqualTo(14f)
        assertThat(adaptiveSnap(63.0f, fineMode = false)).isEqualTo(65f)
        assertThat(adaptiveSnap(194.0f, fineMode = false)).isEqualTo(190f)
    }

    @Test
    fun `touching a gliding ruler stops it until the next drag`() {
        var grams by mutableIntStateOf(195)
        var settles = 0
        compose.setContent {
            KatekiTheme(dark = false) {
                GramRuler(
                    grams = grams,
                    onGramsChange = { grams = it },
                    onSettle = { settles++ },
                    accessibilityLabel = "Grams",
                    modifier = Modifier.testTag("ruler"),
                )
            }
        }

        compose.mainClock.autoAdvance = false
        val ruler = compose.onNodeWithTag("ruler")
        ruler.performTouchInput { swipeLeft(startX = right - 8f, endX = centerX, durationMillis = 80) }
        compose.mainClock.advanceTimeBy(64)
        ruler.performTouchInput { down(center) }
        val grabbed =
            compose.runOnIdle {
                assertThat(settles).isEqualTo(0)
                grams
            }

        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertThat(grams).isEqualTo(grabbed) }
        ruler.performTouchInput { up() }
        compose.runOnIdle {
            assertThat(grams).isEqualTo(grabbed)
            assertThat(settles).isEqualTo(1)
        }
    }

    @Test
    fun `gram ruler syncs when external grams change`() {
        var grams by mutableIntStateOf(120)
        compose.setContent {
            KatekiTheme(dark = false) {
                GramRuler(
                    grams = grams,
                    onGramsChange = { grams = it },
                    onSettle = {},
                    accessibilityLabel = "Grams",
                    modifier = Modifier.testTag("ruler"),
                )
            }
        }
        grams = 157
        compose.onNodeWithTag("ruler").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "157 g"))
    }

    @Test
    fun `accessibility adjustment saves the selected gram`() {
        var grams by mutableIntStateOf(120)
        var savedGrams = 0
        compose.setContent {
            KatekiTheme(dark = false) {
                GramRuler(
                    grams = grams,
                    onGramsChange = { grams = it },
                    onSettle = { savedGrams = grams },
                    accessibilityLabel = "Grams",
                )
            }
        }

        compose.onNodeWithContentDescription("Grams").performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
            assertThat(setProgress(125f)).isTrue()
        }
        compose.runOnIdle { assertThat(savedGrams).isEqualTo(125) }
    }

    @Test
    fun `timeToSlot and slotToLocalTime clamp to day bounds`() {
        assertThat(slotToLocalTime(-5)).isEqualTo(LocalTime.of(0, 0))
        assertThat(slotToLocalTime(0)).isEqualTo(LocalTime.of(0, 0))
        assertThat(slotToLocalTime(287)).isEqualTo(LocalTime.of(23, 55))
        assertThat(slotToLocalTime(999)).isEqualTo(LocalTime.of(23, 55))
        assertThat(timeToSlot(LocalTime.of(23, 59))).isEqualTo(287f)
    }

    @Test
    fun `time ruler snaps odd minutes to 5 minute steps on drag and supports TalkBack setProgress`() {
        var time by mutableStateOf(LocalTime.of(14, 7))
        var slotPx = 0f
        var touchSlop = 0f
        compose.setContent {
            slotPx = with(LocalDensity.current) { 10.dp.toPx() }
            touchSlop = LocalViewConfiguration.current.touchSlop
            KatekiTheme(dark = false) {
                TimeRuler(
                    time = time,
                    onTimeChange = { time = it },
                    accessibilityLabel = "Meal time",
                    modifier = Modifier.testTag("time_ruler"),
                )
            }
        }

        val ruler = compose.onNodeWithTag("time_ruler")
        // A tiny drag releasing within the 14:05 slot still snaps 14:07 -> 14:05 cleanly.
        ruler.performTouchInput {
            down(center)
            moveBy(Offset(touchSlop + slotPx * 0.25f, 0f), delayMillis = 200)
            advanceEventTime(200)
            up()
        }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(14, 5)) }

        compose.onNodeWithContentDescription("Meal time").performSemanticsAction(SemanticsActions.SetProgress) { setProgress ->
            assertThat(setProgress(798f)).isTrue()
        }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(13, 20)) }
    }

    @Test
    fun `time ruler steps by 5 or 60 minutes with arrow keys and snaps immediately under reduced motion`() {
        var time by mutableStateOf(LocalTime.of(12, 0))
        val focusRequester = FocusRequester()
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = false) {
                    TimeRuler(
                        time = time,
                        onTimeChange = { time = it },
                        accessibilityLabel = "Meal time",
                        modifier = Modifier.focusRequester(focusRequester).testTag("time_ruler"),
                    )
                }
            }
        }

        compose.runOnIdle { focusRequester.requestFocus() }
        val ruler = compose.onNodeWithTag("time_ruler")
        ruler.performKeyInput { pressKey(Key.DirectionRight) }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(12, 5)) }
        ruler.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(13, 5)) }
        ruler.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionLeft) } }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(12, 5)) }
        ruler.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.runOnIdle { assertThat(time).isEqualTo(LocalTime.of(12, 0)) }

        ruler.performTouchInput { swipeLeft(startX = right - 8f, endX = centerX, durationMillis = 80) }
        compose.runOnIdle {
            assertThat(time.isAfter(LocalTime.of(12, 0))).isTrue()
            assertThat(time.minute % 5).isEqualTo(0)
        }
    }
}
