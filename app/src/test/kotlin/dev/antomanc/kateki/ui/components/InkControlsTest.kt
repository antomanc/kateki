package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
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
class InkControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `signed deltas and checks do not move either answer even during reversal`() {
        var index by mutableIntStateOf(0)
        compose.setContent {
            KatekiTheme(dark = true) {
                val options =
                    persistentListOf(
                        Segment("Soya", if (index == 0) null else "+5P"),
                        Segment("Oat", if (index == 1) null else "−5P"),
                    )
                SegmentedSwitch(options, index, { index = it }, Modifier.testTag("group"))
            }
        }

        fun anchor(label: String) = compose.onNodeWithText(label, useUnmergedTree = true).getBoundsInRoot()
        val group = compose.onNodeWithTag("group").getBoundsInRoot()
        val soya = anchor("Soya")
        val oat = anchor("Oat")
        assertThat(soya.top).isEqualTo(oat.top)
        assertThat(group.bottom.value - group.top.value).isAtLeast(48f)
        compose.mainClock.autoAdvance = false
        for (next in listOf("Oat", "Soya", "Oat")) {
            compose.onNodeWithText(next).performClick()
            compose.mainClock.advanceTimeBy(48)
            compose.onNodeWithText(next).assertIsSelected()
            assertThat(anchor("Soya")).isEqualTo(soya)
            assertThat(anchor("Oat")).isEqualTo(oat)
            assertThat(compose.onNodeWithTag("group").getBoundsInRoot()).isEqualTo(group)
        }
    }

    @Test
    fun `a narrow setting with large translated labels stacks with all three answers reachable`() {
        val choices = persistentListOf(Segment("Ganze Woche"), Segment("Heute verbleibend"), Segment("Eigene Werte"))
        var index by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.6f)) {
                KatekiTheme(dark = false) {
                    SegmentedSwitch(choices, index, { index = it }, Modifier.width(165.dp), showCheck = false)
                }
            }
        }
        var edge = 0.dp
        choices.forEach {
            val item = compose.onNodeWithText(it.label).assertIsDisplayed()
            val bounds = item.getBoundsInRoot()
            assertThat(bounds.top.value).isAtLeast(edge.value)
            assertThat((bounds.bottom - bounds.top).value).isAtLeast(48f)
            assertThat(bounds.right.value).isAtMost(165f)
            edge = bounds.bottom
            item.performClick().assertIsSelected()
        }
        assertThat(index).isEqualTo(2)
    }

    @Test
    fun `page changes leave only one live page with identical geometry even on a reduction mid-turn`() {
        var page by mutableIntStateOf(0)
        var reduced by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                KatekiTheme(dark = true) {
                    Column {
                        Box(Modifier.size(200.dp).turnPage(page).testTag("page")) { Text(page.toString()) }
                        Box(Modifier.size(32.dp).testTag("below"))
                    }
                }
            }
        }

        fun pageBounds() = compose.onNodeWithTag("page").getBoundsInRoot()
        val before = pageBounds()
        val below = compose.onNodeWithTag("below").getBoundsInRoot()
        compose.mainClock.autoAdvance = false
        for (next in listOf(2, 1, 0, 1, 2)) {
            val old = page
            compose.runOnIdle { page = next }
            compose.waitForIdle()
            androidx.compose.runtime.snapshots.Snapshot
                .sendApplyNotifications()
            compose.mainClock.advanceTimeBy(48)
            if (next == 0) compose.runOnIdle { reduced = true }
            compose.mainClock.advanceTimeBy(32)
            compose.onNodeWithText(old.toString()).assertDoesNotExist()
            compose.onNodeWithText(next.toString()).assertIsDisplayed()
            assertThat(pageBounds()).isEqualTo(before)
            assertThat(compose.onNodeWithTag("below").getBoundsInRoot()).isEqualTo(below)
        }
    }

    @Test
    fun `sheets trade decorative space for usable keyboard height and respect safety insets`() {
        assertThat(sheetHeadroom(800.dp, 0.dp, 150.dp, 24.dp)).isEqualTo(174.dp)
        assertThat(sheetHeadroom(800.dp, 0.dp, HeadingPeek, 32.dp)).isEqualTo(90.dp)
        assertThat(sheetHeadroom(800.dp, 310.dp, 150.dp, 24.dp)).isEqualTo(90.dp)
        assertThat(sheetHeadroom(360.dp, 190.dp, 150.dp, 24.dp)).isEqualTo(24.dp)
        assertThat(sheetHeadroom(80.dp, 110.dp, 150.dp, 24.dp)).isEqualTo(0.dp)
    }
}
