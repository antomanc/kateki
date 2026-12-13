package dev.antomanc.kateki.ui.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.ui.settings.OtherAppsSection
import dev.antomanc.kateki.ui.settings.ReleaseSection
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.updates.REPOSITORY
import dev.antomanc.kateki.updates.StableRelease
import dev.antomanc.kateki.updates.UpdateCenter
import dev.antomanc.kateki.updates.UpdateState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Fictional release. Both links are intercepted; no network, install or GitHub login in screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseScreenshotTest : ScreenshotHarness() {
    private val opened = mutableListOf<String>()
    private val handler =
        object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }

    private fun render(name: String, dark: Boolean, supported: Boolean = true) {
        val center = UpdateCenter(ApplicationProvider.getApplicationContext<Application>())
        val release = StableRelease("2.0.0", 14_500_000L, "a".repeat(64))
        val fixture = UpdateState(automatic = true, offer = release)
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true, LocalUriHandler provides handler) {
                KatekiTheme(dark = dark) {
                    val canvas = Modifier.fillMaxSize().background(KatekiTheme.colors.canvas)
                    Column(canvas.verticalScroll(rememberScrollState()).padding(22.dp)) {
                        ReleaseSection(center, fixture, supported, version = "1.9.9")
                        OtherAppsSection()
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_release_$name.png")
        assertThat(opened).isEmpty()
        if (supported) {
            compose.onNodeWithText("Scarica aggiornamento").assertIsDisplayed()
            compose.onNodeWithText("Novità della 2.0.0 · 15 MB ↗").performClick()
            assertThat(opened).containsExactly(release.notes)
        } else {
            compose.onNodeWithText("Scarica aggiornamento").assertDoesNotExist()
        }
        compose.onNodeWithText("Lascia una stella su GitHub ↗").performClick()
        assertThat(opened.last()).isEqualTo(REPOSITORY)
    }

    @Test
    @Config(qualifiers = "it-w360dp-h800dp-xxhdpi")
    fun updateWashi() = render("360_washi", dark = false)

    @Test
    @Config(qualifiers = "it-w360dp-h800dp-xxhdpi")
    fun updateSumi() = render("360_sumi", dark = true)

    @Test
    @Config(qualifiers = "it-w720dp-h840dp-xhdpi")
    fun updateUnfolded() = render("720_washi", dark = false)

    @Test
    @Config(qualifiers = "it-w720dp-h840dp-xhdpi")
    fun storeBuild() = render("720_sumi", dark = true, supported = false)
}
