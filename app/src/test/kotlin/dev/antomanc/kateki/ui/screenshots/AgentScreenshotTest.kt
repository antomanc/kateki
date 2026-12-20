package dev.antomanc.kateki.ui.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antomanc.kateki.core.sync.AgentRecord
import dev.antomanc.kateki.ui.settings.RemoteSyncActions
import dev.antomanc.kateki.ui.settings.RemoteSyncSection
import dev.antomanc.kateki.ui.settings.RemoteSyncUiState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SMALL = "it-w360dp-h800dp-xxhdpi"
private const val LARGE = "it-w720dp-h840dp-xhdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentScreenshotTest : ScreenshotHarness() {
    private fun agents(dark: Boolean, width: Int) {
        val state =
            RemoteSyncUiState(
                enabled = true,
                hasToken = true,
                savedServerUrl = "https://home.example",
                serverUrlDraft = "https://home.example",
                records = listOf(AgentRecord("alias", "Colazione", "Yogurt di soia", 250.0)),
            )
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = dark) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(KatekiTheme.colors.canvas)
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    ) {
                        RemoteSyncSection(state, NoAgentActions)
                    }
                }
            }
        }
        compose.onNodeWithText("Alias alimentari").performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_agents_${width}_${if (dark) "sumi" else "washi"}.png")
    }

    @Test
    @Config(qualifiers = SMALL)
    fun smallLight() = agents(false, 360)

    @Test
    @Config(qualifiers = SMALL)
    fun smallDark() = agents(true, 360)

    @Test
    @Config(qualifiers = LARGE)
    fun largeLight() = agents(false, 720)

    @Test
    @Config(qualifiers = LARGE)
    fun largeDark() = agents(true, 720)
}

private object NoAgentActions : RemoteSyncActions {
    override fun onEnabledChange(enabled: Boolean) = Unit

    override fun onServerUrlDraftChange(url: String) = Unit

    override fun onServerUrlSave() = Unit

    override fun onTokenSave(token: String) = Unit

    override fun onTokenClear() = Unit

    override fun onRecord(record: AgentRecord, delete: Boolean) = Unit

    override fun onUndo(id: String) = Unit

    override fun onSyncNow() = Unit
}
