package dev.antomanc.kateki.platform

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Where photos go and how they are removed; the ViewModel only sees URIs. */
fun interface MealPhotos {
    suspend fun delete(uri: String)
}

/**
 * Copies a picture another app shared ([uri], `content:`) into the store and returns its `file:`
 * URI. Throws [IOException] when it cannot be read as a picture and [SecurityException] when the
 * grant to read it is gone.
 */
fun interface SharedPhotoImport {
    suspend fun import(uri: String): String
}

/**
 * Meal photos in app-private storage (SPEC §1): long edge at most 1024 px, WebP, never in the
 * gallery. Re-encoding also drops EXIF, location included.
 */
class MealPhotoStore(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MealPhotos {
    /**
     * Rotates the frame upright, scales it down and saves it; returns its `file:` URI. The WebP is
     * written to a temporary file and renamed only once it is complete, so a failed write leaves
     * no half photo behind; it throws [IOException] instead.
     */
    suspend fun save(
        frame: Bitmap,
        rotationDegrees: Int,
    ): String =
        withContext(dispatcher) {
            val scale = (MAX_EDGE.toFloat() / max(frame.width, frame.height)).coerceAtMost(1f)
            val upright =
                if (scale == 1f && rotationDegrees % 360 == 0) {
                    frame
                } else {
                    val matrix =
                        Matrix().apply {
                            postScale(scale, scale)
                            postRotate(rotationDegrees.toFloat())
                        }
                    Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
                }
            try {
                directory.mkdirs()
                val name = UUID.randomUUID().toString()
                val partial = File(directory, "$name.part")
                val file = File(directory, "$name.webp")
                try {
                    val written = partial.outputStream().use { upright.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, it) }
                    if (!written) throw IOException("The photo could not be encoded")
                    if (!partial.renameTo(file)) throw IOException("The photo could not be stored")
                } finally {
                    partial.delete()
                }
                Uri.fromFile(file).toString()
            } finally {
                if (upright !== frame) upright.recycle()
            }
        }

    /**
     * Copies a picture from the gallery or another app ([uri], usually `content:`) into the store,
     * upright (ImageDecoder applies the EXIF rotation) and sampled down while decoding, so a huge
     * picture never decodes at full size; one beyond [MAX_SOURCE_PIXELS] is refused unread. Throws
     * [IOException] when it cannot be opened or is not an image, and [SecurityException] when the
     * grant to read it is gone. Cancelled after the copy is written, it deletes the copy.
     */
    suspend fun import(
        contentResolver: ContentResolver,
        uri: Uri,
    ): String {
        var copy: String? = null
        try {
            return withContext(dispatcher) { decodeAndSave(contentResolver, uri).also { copy = it } }
        } catch (e: CancellationException) {
            copy?.let { withContext(NonCancellable) { delete(it) } }
            throw e
        }
    }

    private suspend fun decodeAndSave(
        contentResolver: ContentResolver,
        uri: Uri,
    ): String {
        val bitmap =
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                    checkSource(info)
                    val scale = (MAX_EDGE.toFloat() / max(info.size.width, info.size.height)).coerceAtMost(1f)
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1),
                    )
                    // A software bitmap, so it can be compressed.
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } catch (e: IllegalArgumentException) {
                // A URI no provider can open.
                throw IOException("No provider opens this picture", e)
            }
        return try {
            save(bitmap, rotationDegrees = 0)
        } finally {
            bitmap.recycle()
        }
    }

    /** Refuses, before any pixel is decoded, what is not a picture or would cost too much to decode. */
    private fun checkSource(info: ImageDecoder.ImageInfo) {
        val reason =
            when {
                !info.mimeType.startsWith("image/") -> "Not a picture: ${info.mimeType}"
                info.size.width.toLong() * info.size.height > MAX_SOURCE_PIXELS -> "The picture is too large"
                else -> return
            }
        throw IOException(reason)
    }

    override suspend fun delete(uri: String) {
        val path = Uri.parse(uri).path ?: return
        val file = File(path)
        // Only files this store wrote: a URI from elsewhere is never deleted.
        if (file.parentFile?.canonicalPath == directory.canonicalPath) withContext(dispatcher) { file.delete() }
    }

    companion object {
        const val MAX_EDGE = 1024

        /** A picture larger than this (a panorama, a poster scan) is not worth decoding for a meal. */
        const val MAX_SOURCE_PIXELS = 100_000_000L
        private const val QUALITY = 80

        /** The size a frame should have before [save], to keep memory low: about twice the stored edge. */
        val captureEdge: Int = (MAX_EDGE * 1.5).roundToInt()
    }
}
