package dev.antomanc.kateki.ui.diary

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuantityEditorTest {
    @get:Rule
    val compose = createComposeRule()

    private var draft: Double? = null
    private var commits = 0

    @Test
    fun switchingUnitsAloneNeverPreviewsRoundedGrams() {
        val input = open()
        val toggle = compose.onNodeWithTag("portion_unit")
        toggle.performClick()
        toggle.performClick()
        input.performImeAction()
        assertThat(draft).isNull()
        assertThat(commits).isEqualTo(1)
    }

    @Test
    fun enteredOuncesSurviveSwitchingBackToGrams() {
        val input = open()
        val toggle = compose.onNodeWithTag("portion_unit")
        toggle.performClick()
        input.performTextReplacement("2,5")
        toggle.performClick()
        input.performImeAction()
        assertThat(draft).isWithin(0.000001).of(70.8738078125)
    }

    @Test
    fun piecesConvertToEdibleGramsBeforeConfirmation() {
        var saved = 0.0
        compose.setContent {
            KatekiTheme(dark = false) {
                ExactGramsField(262.0, "Arance", { draft = it }, { saved = it }, pieceGrams = 131.0)
            }
        }
        compose.onNodeWithContentDescription("Arance").performTextReplacement("3")
        compose.onNodeWithContentDescription("Arance").performImeAction()
        assertThat(saved).isEqualTo(393.0)
    }

    private fun open() =
        compose.run {
            setContent {
                KatekiTheme(dark = false) {
                    ExactGramsField(69.0, "Rice", { draft = it }, { commits++ })
                }
            }
            onNodeWithContentDescription("Rice").assertIsFocused()
        }

    @Test
    fun typingReplacesSelectionAndPreviewsBeforeDone() {
        val input = open().apply { performTextInput("100") }
        compose.waitForIdle()
        assertThat(draft).isEqualTo(100.0)
        assertThat(commits).isEqualTo(0)
        input.performImeAction()
        assertThat(commits).isEqualTo(1)
    }

    @Test
    fun decimalCommaAndCheckButton() {
        open().performTextReplacement("12,5")
        compose.onNodeWithTag("exact_grams_done").performClick()
        assertThat(draft).isEqualTo(12.5)
        assertThat(commits).isEqualTo(1)
    }

    @Test
    fun clearingDiscardsPreview() {
        open().run {
            performTextInput("5")
            performTextClearance()
            performImeAction()
        }
        assertThat(draft).isNull()
        assertThat(commits).isEqualTo(0)
    }

    @Test
    fun oversizedPortionCannotCommit() {
        open().run {
            performTextReplacement("2001")
            performImeAction()
        }
        assertThat(draft).isNull()
        assertThat(commits).isEqualTo(0)
    }

    @Test
    fun revertingDoesNotPinTheOriginal() {
        open().run {
            performTextInput("5")
            performTextReplacement("69")
            performImeAction()
        }
        assertThat(draft).isNull()
    }

    @Test
    fun acceptsFractionalGrams() {
        open().run {
            performTextReplacement("0.75")
            performImeAction()
        }
        assertThat(draft).isEqualTo(0.75)
    }
}
