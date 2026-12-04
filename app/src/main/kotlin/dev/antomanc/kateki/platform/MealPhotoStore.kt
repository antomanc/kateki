package dev.antomanc.kateki.platform

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** Where photos go and how they are removed; the ViewModel only sees URIs. */
fun interface MealPhotos {
    suspend fun delete(uri: String)
}

/**
 * Meal photos in app-private storage (SPEC §1): long edge at most 1024 px, WebP, never in the
 * gallery. Re-encoding also drops EXIF, location included.
 */
class MealPhotoStore(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MealPhotos {
    /** Rotates the frame upright, scales it down and saves it; returns its `file:` URI. */
    suspend fun save(
        frame: Bitmap,
        rotationDegrees: Int,
    ): String =
        withContext(dispatcher) {
            val scale = (MAX_EDGE.toFloat() / max(frame.width, frame.height)).coerceAtMost(1f)
            val matrix =
                Matrix().apply {
                    postScale(scale, scale)
                    postRotate(rotationDegrees.toFloat())
                }
            val upright = Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
            directory.mkdirs()
            val file = File(directory, "${UUID.randomUUID()}.webp")
            file.outputStream().use { upright.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, it) }
            if (upright !== frame) upright.recycle()
            Uri.fromFile(file).toString()
        }

    override suspend fun delete(uri: String) {
        val path = Uri.parse(uri).path ?: return
        val file = File(path)
        // Only files this store wrote: a URI from elsewhere is never deleted.
        if (file.parentFile?.canonicalPath == directory.canonicalPath) withContext(dispatcher) { file.delete() }
    }

    companion object {
        const val MAX_EDGE = 1024
        private const val QUALITY = 80

        /** The size a frame should have before [save], to keep memory low: about twice the stored edge. */
        val captureEdge: Int = (MAX_EDGE * 1.5).roundToInt()
    }
}
