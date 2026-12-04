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
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.max

/**
 * Reads a meal photo for the model, scaled so its long edge is at most [MAX_EDGE] px (what the
 * vision models look at anyway) and re-encoded as WebP, which strips EXIF location data.
 */
class ContentPhotoReader(
    private val resolver: ContentResolver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PhotoReader {
    override suspend fun read(uri: String): ImageInput? =
        withContext(dispatcher) {
            val bitmap =
                try {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, Uri.parse(uri))) { decoder, info, _ ->
                        val edge = max(info.size.width, info.size.height)
                        if (edge > MAX_EDGE) {
                            val scale = MAX_EDGE.toFloat() / edge
                            decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } catch (_: FileNotFoundException) {
                    return@withContext null
                } catch (_: IOException) {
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

    private companion object {
        const val MAX_EDGE = 1568
        const val QUALITY = 85
    }
}
