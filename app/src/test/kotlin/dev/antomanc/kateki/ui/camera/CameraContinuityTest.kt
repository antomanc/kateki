package dev.antomanc.kateki.ui.camera

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.diary.BarcodeScanState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class CameraContinuityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `idle status is silent and a label never moves the lens or shutter at large type`() {
        var scan by mutableStateOf<BarcodeScanState>(BarcodeScanState.Scanning)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                KatekiTheme(dark = true) {
                    Box(Modifier.size(320.dp, 600.dp)) {
                        CameraSheetLayout(scan, CameraState.Ready, {}, {}, {}, {}, {}) {}
                    }
                }
            }
        }
        val lookup = compose.onNodeWithText("Looking up the product…")
        val shutter = compose.onNodeWithContentDescription("Take photo")
        val frame = compose.onNodeWithTag("camera_frame")
        lookup.assertDoesNotExist()
        val trigger = shutter.assertIsDisplayed().getBoundsInRoot()
        val lens = frame.assertIsDisplayed().getBoundsInRoot()
        val code = "8000000000001"
        for (next in listOf(
            BarcodeScanState.LookingUp(code, 1),
            BarcodeScanState.NotFound(code, 1),
            BarcodeScanState.ScanningLabel(code, 1),
            BarcodeScanState.ExtractingLabel(code, 1),
            BarcodeScanState.Scanning,
        )) {
            scan = next
            compose.waitForIdle()
            if (next is BarcodeScanState.LookingUp) {
                lookup.assertIsDisplayed()
                shutter.assertIsNotEnabled()
            } else {
                lookup.assertDoesNotExist()
            }
            if (next is BarcodeScanState.NotFound) {
                val scanAction = compose.onNodeWithText("Scan the label").assertIsDisplayed().getBoundsInRoot()
                assertThat((scanAction.bottom - scanAction.top).value).isAtLeast(48f)
            }
            assertThat(frame.getBoundsInRoot()).isEqualTo(lens)
            assertThat(shutter.getBoundsInRoot()).isEqualTo(trigger)
        }
    }
}
