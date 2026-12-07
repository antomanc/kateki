package dev.antomanc.kateki.core.data.health

import android.os.RemoteException
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class HealthConnectGuardTest {
    private val permissions = setOf("read", "write")
    private var granted: () -> Set<String> = { permissions }
    private val guard = HealthConnectGuard(permissions) { granted() }

    private fun failing(error: Exception): Exception =
        assertThrows(Exception::class.java) { runBlocking { guard.call<Unit> { throw error } } }

    @Test
    fun `a refusal with a permission gone is a revocation`() {
        granted = { setOf("write") }

        assertThat(failing(SecurityException("revoked"))).isInstanceOf(SinkRevokedException::class.java)
    }

    @Test
    fun `a refusal with the permissions granted, or unknown, is only unavailable`() {
        assertThat(failing(SecurityException("background read"))).isInstanceOf(HealthUnavailableException::class.java)

        granted = { throw RemoteException("service died") }
        assertThat(failing(SecurityException("refused"))).isInstanceOf(HealthUnavailableException::class.java)
    }

    @Test
    fun `service failures are unavailable, never a crash or a revocation`() {
        for (error in listOf(RemoteException("died"), IOException("busy"), IllegalStateException("not installed"))) {
            assertThat(failing(error)).isInstanceOf(HealthUnavailableException::class.java)
        }
    }

    @Test
    fun `cancellation goes through unchanged`() {
        assertThat(failing(CancellationException("stopped"))).isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun `a call that works returns its value`() {
        assertThat(runBlocking { guard.call { 42 } }).isEqualTo(42)
    }
}
