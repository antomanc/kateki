package dev.antomanc.kateki.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antomanc.kateki.ui.theme.KatekiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w360dp-h800dp-xxhdpi")
class OtherAppsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun listsTheOtherTwoAppsOnGitHub() {
        assertEquals(
            listOf("Ameki" to "https://github.com/antomanc/ameki", "Tameki" to "https://github.com/antomanc/tameki"),
            otherApps.map { it.name to it.url },
        )
    }

    @Test
    fun tappingAnAppOpensItsPage() {
        val opened = mutableListOf<String>()
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                KatekiTheme(dark = false) { OtherAppsSection() }
            }
        }

        compose.onNodeWithText("Weather widgets for your home screen").assertExists()
        compose.onNodeWithText("Tameki").performClick()

        assertEquals(listOf("https://github.com/antomanc/tameki"), opened)
    }
}
