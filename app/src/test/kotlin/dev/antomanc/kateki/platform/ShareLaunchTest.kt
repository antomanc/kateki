package dev.antomanc.kateki.platform

import android.content.Intent
import android.net.Uri
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShareLaunchTest {
    private val photo = Uri.parse("content://media/external/images/media/42")

    private fun send(
        type: String,
        text: String? = null,
        stream: Uri? = null,
    ) = Intent(Intent.ACTION_SEND).apply {
        setType(type)
        text?.let { putExtra(Intent.EXTRA_TEXT, it) }
        stream?.let { putExtra(Intent.EXTRA_STREAM, it) }
    }

    @Test
    fun `a shared picture comes with its caption`() {
        assertThat(ShareLaunch.parse(send("image/jpeg", text = "  pasta al pomodoro \n", stream = photo)))
            .isEqualTo(SharedMeal("pasta al pomodoro", photo))
    }

    @Test
    fun `shared text alone is trimmed and capped`() {
        val long = "a".repeat(ShareLaunch.MAX_TEXT + 40)

        assertThat(ShareLaunch.parse(send("text/plain", text = long))?.text).hasLength(ShareLaunch.MAX_TEXT)
        assertThat(ShareLaunch.parse(send("text/plain", text = "two eggs"))).isEqualTo(SharedMeal("two eggs", null))
    }

    @Test
    fun `nothing usable, another action, or no intent is not a share`() {
        assertThat(ShareLaunch.parse(send("text/plain", text = "   "))).isNull()
        assertThat(ShareLaunch.parse(send("application/pdf", stream = photo))).isNull()
        assertThat(ShareLaunch.parse(Intent(Intent.ACTION_MAIN).putExtra(Intent.EXTRA_TEXT, "eggs"))).isNull()
        assertThat(ShareLaunch.parse(null)).isNull()
    }
}
