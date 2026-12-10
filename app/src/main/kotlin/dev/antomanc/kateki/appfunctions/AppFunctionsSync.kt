package dev.antomanc.kateki.appfunctions

import android.content.Context
import android.os.Build
import androidx.appfunctions.AppFunctionManager
import kotlinx.coroutines.CancellationException
import android.app.appfunctions.AppFunctionManager as PlatformAppFunctionManager

/**
 * Keeps Android's [AppFunctionManager] enabled state aligned with Kateki's opt-in setting so
 * functions stay hidden from on-device assistants until turned on in Settings.
 */
internal object AppFunctionsSync {
    /** All function identifiers generated for [KatekiAppFunctionService]. */
    fun functionIds(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            listOf(
                KatekiAppFunctionService.FUNCTION_ID_GET_REMAINING_MACROS,
                KatekiAppFunctionService.FUNCTION_ID_GET_TODAY_SUMMARY,
                KatekiAppFunctionService.FUNCTION_ID_QUICK_LOG_MEAL,
            )
        } else {
            emptyList()
        }

    suspend fun sync(
        context: Context,
        enabled: Boolean,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return
        if (context.getSystemService(PlatformAppFunctionManager::class.java) == null) return
        val manager = AppFunctionManager.getInstance(context) ?: return
        sync(manager, enabled, functionIds())
    }

    internal suspend fun sync(
        manager: AppFunctionManager,
        enabled: Boolean,
        ids: List<String>,
    ) {
        val state =
            if (enabled) {
                AppFunctionManager.APP_FUNCTION_STATE_ENABLED
            } else {
                AppFunctionManager.APP_FUNCTION_STATE_DISABLED
            }
        for (id in ids) {
            try {
                manager.setAppFunctionEnabled(id, state)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                // System indexer has not indexed this function yet; next launch or toggle retries.
            } catch (_: IllegalStateException) {
                // Platform AppFunction service unavailable for this user or profile.
            }
        }
    }
}
