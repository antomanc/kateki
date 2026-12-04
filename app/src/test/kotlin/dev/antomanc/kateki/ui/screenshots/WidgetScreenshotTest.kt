package dev.antomanc.kateki.ui.screenshots

import android.content.Context
import android.os.Bundle
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.widget.TodayWidgetContent
import dev.antomanc.kateki.widget.TodayWidgetState
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home screen widget rendered through RemoteViews, as a launcher would, on a neutral wallpaper. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "it-w411dp-h891dp-xxhdpi")
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
class WidgetScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun capture(
        name: String,
        size: DpSize,
        theme: ThemePreference,
    ) {
        val state = TodayWidgetState.Sample.copy(theme = theme)
        val views =
            runBlocking {
                GlanceRemoteViews().compose(context, size, appWidgetOptions = Bundle()) { TodayWidgetContent(state) }.remoteViews
            }
        compose.setContent {
            Box(Modifier.background(Wallpaper).padding(16.dp)) {
                AndroidView(
                    factory = { parent -> FrameLayout(parent).apply { addView(views.apply(parent, this)) } },
                    modifier = Modifier.size(size),
                )
            }
        }
        val suffix = if (theme == ThemePreference.SUMI) "sumi" else "washi"
        compose.onRoot().captureRoboImage("src/test/screenshots/${name}_$suffix.png")
    }

    @Test
    fun widget4x2Washi() = capture("widget_4x2", DpSize(330.dp, 130.dp), ThemePreference.WASHI)

    @Test
    fun widget4x2Sumi() = capture("widget_4x2", DpSize(330.dp, 130.dp), ThemePreference.SUMI)

    @Test
    fun widget4x1Washi() = capture("widget_4x1", DpSize(260.dp, 60.dp), ThemePreference.WASHI)

    @Test
    fun widget4x1Sumi() = capture("widget_4x1", DpSize(260.dp, 60.dp), ThemePreference.SUMI)

    private companion object {
        val Wallpaper = Color(0xFF5B6B63)
    }
}
