package dev.antomanc.kateki.platform

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import dev.antomanc.kateki.MainActivity
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.diary.QuickLog

/**
 * Launcher shortcuts and widget taps that open the day straight into typing, dictating or the
 * camera. Each is an intent to [MainActivity] whose action names the [QuickLog].
 */
object QuickLogLaunch {
    private const val ACTION_PREFIX = "dev.antomanc.kateki.action."

    /** Reaches a running day screen through `onNewIntent` instead of stacking a second one. */
    fun intent(
        context: Context,
        request: QuickLog,
    ): Intent =
        Intent(ACTION_PREFIX + request.name, null, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** The day screen as it is, brought to the front. */
    fun dayIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun parse(intent: Intent?): QuickLog? {
        val action = intent?.action ?: return null
        if (!action.startsWith(ACTION_PREFIX)) return null
        return QuickLog.entries.firstOrNull { it.name == action.removePrefix(ACTION_PREFIX) }
    }

    /**
     * Publishes the three shortcuts in the current language. Dynamic rather than static so the
     * intent always targets this build's package (debug builds carry a suffix).
     */
    fun publishShortcuts(context: Context) {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        manager.dynamicShortcuts = QuickLog.entries.map { shortcut(context, it) }
    }

    /** Tells the launcher which shortcut the user picked, so it can rank and suggest it. */
    fun reportUsed(
        context: Context,
        request: QuickLog,
    ) {
        context.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(id(request))
    }

    private fun shortcut(
        context: Context,
        request: QuickLog,
    ): ShortcutInfo {
        val (short, long, icon) =
            when (request) {
                QuickLog.WRITE -> Triple(R.string.shortcut_write, R.string.shortcut_write_long, R.mipmap.ic_shortcut_write)
                QuickLog.DICTATE -> Triple(R.string.shortcut_dictate, R.string.shortcut_dictate_long, R.mipmap.ic_shortcut_dictate)
                QuickLog.CAMERA -> Triple(R.string.shortcut_camera, R.string.shortcut_camera_long, R.mipmap.ic_shortcut_camera)
            }
        return ShortcutInfo
            .Builder(context, id(request))
            .setShortLabel(context.getString(short))
            .setLongLabel(context.getString(long))
            .setIcon(Icon.createWithResource(context, icon))
            .setIntent(intent(context, request))
            .setRank(request.ordinal)
            .build()
    }

    private fun id(request: QuickLog): String = request.name.lowercase()
}
