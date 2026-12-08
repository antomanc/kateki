package dev.antomanc.kateki.platform

import android.content.ContentResolver
import android.net.Uri
import dev.antomanc.kateki.ui.settings.Documents
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/** Documents the user picked through the Storage Access Framework. */
class ContentDocuments(
    private val resolver: ContentResolver,
) : Documents {
    // "wt" truncates: a backup saved over an older one must not keep its tail.
    override fun output(uri: String): OutputStream =
        resolver.openOutputStream(Uri.parse(uri), "wt") ?: throw FileNotFoundException("No stream for the picked document")

    override fun input(uri: String): InputStream =
        resolver.openInputStream(Uri.parse(uri)) ?: throw FileNotFoundException("No stream for the picked document")
}
