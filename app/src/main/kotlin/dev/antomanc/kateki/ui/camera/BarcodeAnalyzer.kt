package dev.antomanc.kateki.ui.camera

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

private const val CROP_FRACTION = 0.8f
private const val QUARTER_TURN = 90
private const val THREE_QUARTER_TURN = 270
private val RetailBarcodeFormats =
    listOf(
        BarcodeFormat.EAN_13,
        BarcodeFormat.EAN_8,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
    )

/**
 * Pure open-source on-device 1D retail barcode decoder built on ZXing.
 *
 * Scans the central viewfinder band in the phone's upright orientation first (rotating 90 degrees
 * when the camera sensor delivers a landscape buffer for a portrait screen) and falls back to the
 * perpendicular axis so barcodes held either horizontally or vertically read without turning the
 * package. Single-threaded: intended to live on one [ImageAnalysis] worker thread.
 */
internal class BarcodeDecoder {
    private val reader =
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to RetailBarcodeFormats,
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
    private var rotatedBuffer = ByteArray(0)

    fun decode(
        luma: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int,
    ): String? {
        if (width <= 0 || height <= 0 || luma.size < width * height) return null
        val preferRotated = rotationDegrees == QUARTER_TURN || rotationDegrees == THREE_QUARTER_TURN
        return if (preferRotated) {
            decodeRotated(luma, width, height) ?: decodeUpright(luma, width, height)
        } else {
            decodeUpright(luma, width, height) ?: decodeRotated(luma, width, height)
        }
    }

    private fun decodeUpright(
        luma: ByteArray,
        width: Int,
        height: Int,
    ): String? {
        val cropW = (width * CROP_FRACTION).toInt().coerceIn(1, width)
        val cropH = (height * CROP_FRACTION).toInt().coerceIn(1, height)
        val left = (width - cropW) / 2
        val top = (height - cropH) / 2
        return decodeSource(PlanarYUVLuminanceSource(luma, width, height, left, top, cropW, cropH, false))
    }

    private fun decodeRotated(
        luma: ByteArray,
        width: Int,
        height: Int,
    ): String? {
        val cropW = (width * CROP_FRACTION).toInt().coerceIn(1, width)
        val cropH = (height * CROP_FRACTION).toInt().coerceIn(1, height)
        val left = (width - cropW) / 2
        val top = (height - cropH) / 2
        val needed = cropW * cropH
        if (rotatedBuffer.size < needed) rotatedBuffer = ByteArray(needed)
        val rotated = rotatedBuffer
        for (y in 0 until cropH) {
            val srcRow = (top + y) * width + left
            val dstCol = cropH - 1 - y
            for (x in 0 until cropW) {
                rotated[x * cropH + dstCol] = luma[srcRow + x]
            }
        }
        return decodeSource(PlanarYUVLuminanceSource(rotated, cropH, cropW, 0, 0, cropH, cropW, false))
    }

    private fun decodeSource(source: PlanarYUVLuminanceSource): String? =
        try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: NotFoundException) {
            null
        } finally {
            reader.reset()
        }
}

/**
 * CameraX [ImageAnalysis.Analyzer] that extracts the Y (luma) plane from `YUV_420_888` frames and
 * hands them to [BarcodeDecoder]. Skips work while [readsBarcodes] is false (e.g. while aiming at
 * a nutrition label).
 */
internal class BarcodeAnalyzer(
    private val readsBarcodes: () -> Boolean,
    private val onBarcode: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val decoder = BarcodeDecoder()
    private var lumaBuffer = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        image.use { proxy ->
            if (!readsBarcodes()) return
            val plane = proxy.planes.firstOrNull() ?: return
            val width = proxy.width
            val height = proxy.height
            if (width <= 0 || height <= 0) return
            val luma = extractLuma(plane, width, height)
            val code = decoder.decode(luma, width, height, proxy.imageInfo.rotationDegrees)
            if (code != null) onBarcode(code)
        }
    }

    private fun extractLuma(
        plane: ImageProxy.PlaneProxy,
        width: Int,
        height: Int,
    ): ByteArray {
        val size = width * height
        if (lumaBuffer.size < size) lumaBuffer = ByteArray(size)
        val out = lumaBuffer
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride == 1 && rowStride == width) {
            buffer.position(0)
            buffer.get(out, 0, size)
        } else if (pixelStride == 1) {
            for (row in 0 until height) {
                buffer.position(row * rowStride)
                buffer.get(out, row * width, width)
            }
        } else {
            for (row in 0 until height) {
                val rowOffset = row * rowStride
                val outRow = row * width
                for (col in 0 until width) {
                    out[outRow + col] = buffer.get(rowOffset + col * pixelStride)
                }
            }
        }
        return out
    }
}
