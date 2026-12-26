package dev.antomanc.kateki.platform

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import dev.antomanc.kateki.core.ai.agent.PhotoReader
import dev.antomanc.kateki.core.ai.llm.ImageInput
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max

/**
 * Reads a meal photo for the model, scaled so its long edge is at most [MAX_EDGE] px (what the
 * vision models look at anyway) and re-encoded as WebP, which strips EXIF location data.
 * Local WebP photos already saved by [MealPhotoStore] are passed through directly without
 * redundant decode + re-encode.
 */
class ContentPhotoReader(
    private val resolver: ContentResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PhotoReader {
    override suspend fun read(uri: String): ImageInput? =
        withContext(dispatcher) {
            val parsed = Uri.parse(uri)
            readStoredWebp(parsed)?.let { return@withContext it }
            val bitmap =
                try {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, parsed)) { decoder, info, _ ->
                        val edge = max(info.size.width, info.size.height)
                        if (edge > MAX_EDGE) {
                            val scale = MAX_EDGE.toFloat() / edge
                            decoder.setTargetSize(
                                (info.size.width * scale).toInt().coerceAtLeast(1),
                                (info.size.height * scale).toInt().coerceAtLeast(1),
                            )
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } catch (_: FileNotFoundException) {
                    return@withContext null
                } catch (_: IOException) {
                    return@withContext null
                } catch (_: SecurityException) {
                    return@withContext null
                } catch (_: IllegalArgumentException) {
                    return@withContext null
                }
            val bytes =
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, out)
                    bitmap.recycle()
                    out.toByteArray()
                }
            ImageInput(mimeType = "image/webp", base64 = Base64.encodeToString(bytes, Base64.NO_WRAP))
        }

    private fun readStoredWebp(uri: Uri): ImageInput? {
        if (uri.scheme != "file") return null
        val path = uri.path ?: return null
        val file = File(path)
        if (!file.isFile || !file.extension.equals("webp", ignoreCase = true)) return null
        if (file.parentFile?.name != "meal_photos") return null
        val length = file.length()
        if (length !in 1..MAX_PASSTHROUGH_BYTES) return null
        val bytes =
            try {
                file.readBytes()
            } catch (_: IOException) {
                return null
            }
        return ImageInput(mimeType = "image/webp", base64 = Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    private companion object {
        const val MAX_EDGE = 1568
        const val QUALITY = 85
        const val MAX_PASSTHROUGH_BYTES = 2 * 1024 * 1024L
    }
}
