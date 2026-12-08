package dev.antomanc.kateki.platform

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.SpannableString
import android.text.style.StyleSpan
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

    @Test
    fun `only a content picture counts, never a file of ours`() {
        val ours = Uri.parse("file:///data/data/dev.antomanc.kateki/files/secret.webp")

        assertThat(ShareLaunch.parse(send("image/jpeg", stream = ours))).isNull()
        assertThat(ShareLaunch.parse(send("image/jpeg", text = "pasta", stream = ours))).isEqualTo(SharedMeal("pasta", null))
    }

    @Test
    fun `styled text is read as text`() {
        val styled = SpannableString("  two eggs  ").apply { setSpan(StyleSpan(Typeface.BOLD), 2, 5, 0) }
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, styled as CharSequence)

        assertThat(ShareLaunch.parse(intent)).isEqualTo(SharedMeal("two eggs", null))
    }

    @Test
    fun `a share reopened from Recents is not taken again`() {
        val replayed = send("text/plain", text = "two eggs").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)

        assertThat(ShareLaunch.parse(replayed)).isNull()
    }
}
