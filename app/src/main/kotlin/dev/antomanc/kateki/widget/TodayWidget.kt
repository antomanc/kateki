package dev.antomanc.kateki.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import dev.antomanc.kateki.KatekiApplication
import kotlinx.coroutines.flow.first

/** The home screen widget: today's hero and the ways to log, in Sumi & Washi. */
class TodayWidget : GlanceAppWidget() {
    // Exact: the ink bar's segments are measured against the real width, as in the app.
    override val sizeMode: SizeMode = SizeMode.Exact

    override val previewSizeMode = SizeMode.Responsive(setOf(DpSize(320.dp, 120.dp)))

    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val states = (context.applicationContext as KatekiApplication).graph.widgetStates
        val first = states.first()
        provideContent {
            val state by states.collectAsState(first)
            TodayWidgetContent(state)
        }
    }

    override suspend fun providePreview(
        context: Context,
        widgetCategory: Int,
    ) {
        provideContent { TodayWidgetContent(TodayWidgetState.Sample) }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        MidnightRefreshWorker.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        MidnightRefreshWorker.cancel(context)
    }
}

/**
 * Hands the widget picker a live-rendered preview (Android 15+), once per app version: the
 * system rate-limits the call.
 */
internal suspend fun publishWidgetPreview(
    context: Context,
    versionCode: Long,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    if (prefs.getLong(PREVIEW_VERSION, -1) == versionCode) return
    val result = GlanceAppWidgetManager(context).setWidgetPreviews(TodayWidgetReceiver::class)
    if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit { putLong(PREVIEW_VERSION, versionCode) }
}

private const val PREFERENCES = "widget"
private const val PREVIEW_VERSION = "preview_version"
