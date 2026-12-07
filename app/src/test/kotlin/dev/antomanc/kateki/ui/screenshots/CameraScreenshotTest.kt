package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.ui.camera.CameraSheetLayout
import dev.antomanc.kateki.ui.camera.CameraState
import dev.antomanc.kateki.ui.diary.BarcodeScanState
import dev.antomanc.kateki.ui.diary.DayOverlay
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/**
 * Goldens of the camera sheet around an empty viewfinder: a barcode Open Food Facts does not
 * know, with the offer to scan its label, and the label being read.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CameraScreenshotTest : ScreenshotHarness() {
    private fun captureCamera(
        name: String,
        dark: Boolean,
        scan: BarcodeScanState,
    ) = capture(
        name,
        dark,
        state { copy(overlay = DayOverlay.Camera(scan)) },
        camera = {
            CameraSheetLayout(scan, CameraState.Ready, onShutter = {}, onGallery = {}, onScanLabel = {}, onKeepScanning = {}) {}
        },
    )

    private val notFound = BarcodeScanState.NotFound("8000000000001")
    private val reading = BarcodeScanState.ExtractingLabel("8000000000001")

    @Test
    @Config(qualifiers = COMPACT)
    fun notFoundWashi() = captureCamera("camera_not_found_360", dark = false, notFound)

    @Test
    @Config(qualifiers = COMPACT)
    fun notFoundSumi() = captureCamera("camera_not_found_360", dark = true, notFound)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun notFound720Washi() = captureCamera("camera_not_found_720", dark = false, notFound)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun notFound720Sumi() = captureCamera("camera_not_found_720", dark = true, notFound)

    @Test
    @Config(qualifiers = COMPACT)
    fun readingLabelWashi() = captureCamera("camera_reading_label_360", dark = false, reading)

    @Test
    @Config(qualifiers = COMPACT)
    fun readingLabelSumi() = captureCamera("camera_reading_label_360", dark = true, reading)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun readingLabel720Washi() = captureCamera("camera_reading_label_720", dark = false, reading)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun readingLabel720Sumi() = captureCamera("camera_reading_label_720", dark = true, reading)
}
