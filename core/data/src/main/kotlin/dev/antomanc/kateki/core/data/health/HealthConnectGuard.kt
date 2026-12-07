package dev.antomanc.kateki.core.data.health

import android.os.RemoteException
import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Runs Health Connect calls for both mirrors, so a failure never escapes as anything but the
 * two exceptions they handle. A refusal ([SecurityException]) is [SinkRevokedException] only
 * when [granted] confirms one of [permissions] is really gone: Health Connect also refuses
 * reads from the background. Every other refusal, and a service that is gone, busy or broken
 * ([RemoteException], [IOException], [IllegalStateException]), is [HealthUnavailableException]:
 * the change is skipped and the switch stays on.
 */
internal class HealthConnectGuard(
    private val permissions: Set<String>,
    private val granted: suspend () -> Set<String>,
) {
    suspend fun <T> call(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SecurityException) {
            val now = grantedOrNull()
            if (now != null && !now.containsAll(permissions)) throw SinkRevokedException(e)
            throw HealthUnavailableException(e)
        } catch (e: RemoteException) {
            throw HealthUnavailableException(e)
        } catch (e: IOException) {
            throw HealthUnavailableException(e)
        } catch (e: IllegalStateException) {
            // A coroutine's cancellation is an IllegalStateException too: it must go on unchanged.
            if (e is CancellationException) throw e
            throw HealthUnavailableException(e)
        }

    /** The granted permissions, or null when Health Connect cannot say right now. */
    private suspend fun grantedOrNull(): Set<String>? =
        try {
            granted()
        } catch (_: SecurityException) {
            null
        } catch (_: RemoteException) {
            null
        } catch (_: IOException) {
            null
        } catch (e: IllegalStateException) {
            if (e is CancellationException) throw e
            null
        }
}
