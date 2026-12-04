package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.agent.PhotoReader
import dev.antomanc.kateki.core.ai.llm.ImageInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Reads golden photos from disk the way the app sends them: the long edge at most
 * [MAX_EDGE] px. JPEG and PNG are scaled and re-encoded as JPEG; WebP, which the JDK cannot
 * decode, goes as it is.
 */
class FilePhotoReader : PhotoReader {
    override suspend fun read(uri: String): ImageInput? =
        withContext(Dispatchers.IO) {
            val file = File(uri)
            if (!file.isFile) return@withContext null
            if (file.extension.equals("webp", ignoreCase = true)) {
                return@withContext ImageInput("image/webp", file.readBytes().base64())
            }
            val image = ImageIO.read(file) ?: return@withContext null
            ImageInput("image/jpeg", jpeg(scaled(image)).base64())
        }

    private fun scaled(image: BufferedImage): BufferedImage {
        val scale = MAX_EDGE.toDouble() / max(image.width, image.height)
        val width = if (scale < 1) (image.width * scale).roundToInt() else image.width
        val height = if (scale < 1) (image.height * scale).roundToInt() else image.height
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = out.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.drawImage(image, 0, 0, width, height, null)
        graphics.dispose()
        return out
    }

    private fun jpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val bytes = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(bytes).use { stream ->
            writer.output = stream
            val params =
                writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = QUALITY
                }
            writer.write(null, IIOImage(image, null, null), params)
            writer.dispose()
        }
        return bytes.toByteArray()
    }

    private fun ByteArray.base64(): String = Base64.getEncoder().encodeToString(this)

    private companion object {
        const val MAX_EDGE = 1568
        const val QUALITY = 0.85f
    }
}
