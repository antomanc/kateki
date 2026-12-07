package dev.antomanc.kateki.platform

import android.content.Intent
import android.net.Uri

/** What another app shared to Kateki: words, a picture, or both. */
data class SharedMeal(
    val text: String?,
    val imageUri: Uri?,
)

/**
 * The "Share to Kateki" companion of [QuickLogLaunch]: an `ACTION_SEND` from the gallery, a
 * browser or a chat lands on the day with its picture and words in the dock, ready to send.
 */
object ShareLaunch {
    /** Enough for a recipe line or a caption; a whole web page is cut, not pasted. */
    const val MAX_TEXT = 500

    fun parse(intent: Intent?): SharedMeal? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val image =
            intent
                .getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                ?.takeIf { intent.type?.startsWith("image/") == true }
        val text =
            intent
                .getStringExtra(Intent.EXTRA_TEXT)
                ?.trim()
                ?.take(MAX_TEXT)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        return if (text == null && image == null) null else SharedMeal(text, image)
    }
}
