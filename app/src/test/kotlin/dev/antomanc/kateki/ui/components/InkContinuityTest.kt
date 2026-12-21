package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.diary.RemainingBudget
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class InkContinuityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `closing an editor releases focus while its exit is still on screen`() {
        var open by mutableStateOf(true)
        compose.setContent {
            KatekiTheme(dark = true) {
                InkFullScreen(open, { open = false }) {
                    BasicTextField(rememberTextFieldState("150"), Modifier.testTag("quantity"))
                }
            }
        }
        val quantity = compose.onNodeWithTag("quantity")
        quantity.performClick().assertIsFocused()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { open = false }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(64)
        quantity.assertIsDisplayed().assertIsNotFocused()
        compose.mainClock.advanceTimeBy(250)
        quantity.assertDoesNotExist()
    }

    @Test
    fun `an edit and an overage move the ink and its touch boundaries together`() {
        var portions by mutableStateOf(persistentListOf(BarSegment(1, .2f), BarSegment(2, .5f)))
        val taps = mutableListOf<Long>()
        compose.setContent {
            KatekiTheme(dark = false) {
                InkProgressBar(portions, null, "Day", { taps.add(it) }, Modifier.testTag("ink"))
            }
        }
        val ink = compose.onNodeWithTag("ink")
        ink.performTouchInput { click(Offset(width * .4f, centerY)) }
        portions = persistentListOf(BarSegment(1, .6f), BarSegment(2, .2f))
        compose.waitForIdle()
        ink.performTouchInput { click(Offset(width * .4f, centerY)) }
        ink.performTouchInput { click(Offset(width * .82f, centerY)) }
        portions = persistentListOf(BarSegment(1, 1.2f), BarSegment(2, .8f))
        compose.waitForIdle()
        ink.performTouchInput { click(Offset(width * .9f, centerY)) }
        assertThat(taps).containsExactly(2L, 1L, 2L).inOrder()
    }

    @Test
    fun `reduced motion goes straight to the mirrored final interval`() {
        var first by mutableFloatStateOf(.1f)
        var selected = 0L
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true, LocalLayoutDirection provides LayoutDirection.Rtl) {
                KatekiTheme(dark = true) {
                    InkProgressBar(persistentListOf(BarSegment(1, first), BarSegment(2, .2f)), null, "Day", { selected = it })
                }
            }
        }
        compose.mainClock.autoAdvance = false
        first = .6f
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("Day").performTouchInput { click(Offset(width * .25f, centerY)) }
        compose.runOnIdle { assertThat(selected).isEqualTo(2L) }
    }

    @Test
    fun `unit and next row hold their anchors across thousands and overage`() {
        var value by mutableIntStateOf(1_000)
        compose.setContent {
            KatekiTheme(dark = false) {
                Column(Modifier.width(316.dp)) {
                    RemainingBudget(value, wide = false)
                    Box(Modifier.testTag("next"))
                }
            }
        }

        fun unit() = compose.onNodeWithText(if (value < 0) "kcal over" else "kcal left", useUnmergedTree = true).getBoundsInRoot()

        fun next() = compose.onNodeWithTag("next").getBoundsInRoot().top
        val initial = unit()
        val below = next()
        compose.mainClock.autoAdvance = false
        for (amount in listOf(999, 90, 0, -2, -1052)) {
            value = amount
            repeat(3) {
                compose.mainClock.advanceTimeBy(48)
                assertThat(unit().right).isEqualTo(initial.right)
                assertThat(unit().bottom).isEqualTo(initial.bottom)
                assertThat(next()).isEqualTo(below)
            }
        }
    }

    @Test
    fun `narrow pane at large type puts the complete unit on its own line`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                KatekiTheme(dark = true) { RemainingBudget(1352, wide = true, Modifier.width(178.dp)) }
            }
        }
        val amount = compose.onNodeWithContentDescription("1,352", useUnmergedTree = true).getBoundsInRoot()
        val label = compose.onNodeWithText("kcal left", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
        assertThat(label.top.value).isAtLeast(amount.bottom.value)
        assertThat((amount.right - amount.left).value).isAtMost(178f)
    }

    @Test
    fun `only the current dock action is live and IME send never commits dictation`() {
        var text by mutableStateOf("")
        var listening by mutableStateOf(false)
        var sent = 0
        val labels = InputDockLabels("Food", "Talk", "Photo", "Send", "Listening", "Stop", "Note", "Remove")
        compose.setContent {
            KatekiTheme(dark = false) {
                InputDock(text, { text = it }, { sent++ }, {}, {}, labels, listening = listening)
            }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        val anchor = field.getBoundsInRoot().left
        compose.mainClock.autoAdvance = false
        field.performTextInput("rice")
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithContentDescription("Send").assertExists()
        compose.onNodeWithContentDescription("Photo").assertDoesNotExist()
        listening = true
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
        compose.onNodeWithContentDescription("Stop").assertExists()
        field.performImeAction()
        compose.runOnIdle { assertThat(sent).isEqualTo(0) }
        listening = false
        compose.mainClock.advanceTimeBy(100)
        assertThat(field.getBoundsInRoot().left).isEqualTo(anchor)
        compose.onNodeWithContentDescription("Send").performClick()
        compose.runOnIdle { assertThat(sent).isEqualTo(1) }
    }
}
