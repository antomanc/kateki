package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class SupplementsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val multi =
        Supplement(
            7,
            "Multi",
            mapOf(Nutrient.MAGNESIUM to 1200.0, Nutrient.COPPER to 0.004),
            since = LocalDate.of(2026, 11, 1),
        )

    @Test
    fun `opening a supplement and adding a nutrient leaves the saved doses exactly as they were`() {
        val saved = mutableListOf<SupplementDraft>()
        compose.setContent {
            KatekiTheme(dark = false) {
                // In settings the section scrolls with the page.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SupplementsSection(persistentListOf(multi), onSave = { saved += it }, onDelete = {})
                }
            }
        }

        compose.onNodeWithContentDescription("Edit supplement").performClick()
        compose.onNodeWithText("Add a nutrient").performClick()
        // Calcium sorts before magnesium: the new row must not take magnesium's text.
        compose.onNodeWithText("Calcium").performClick()
        compose.onNodeWithContentDescription("Calcium").performTextReplacement("500")
        compose.onNodeWithText("Save").performScrollTo().performClick()

        assertThat(saved.single().doses)
            .containsExactly(Nutrient.CALCIUM, 500.0, Nutrient.MAGNESIUM, 1200.0, Nutrient.COPPER, 0.004)
    }

    @Test
    fun `doses show exactly, without grouping`() {
        assertThat(exactText(1200.0, '.')).isEqualTo("1200")
        assertThat(exactText(0.004, ',')).isEqualTo("0,004")
        assertThat(exactText(12.5, ',')).isEqualTo("12,5")
    }
}
