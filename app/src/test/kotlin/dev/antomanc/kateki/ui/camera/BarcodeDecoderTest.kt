package dev.antomanc.kateki.ui.camera

import com.google.common.truth.Truth.assertThat
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Test

class BarcodeDecoderTest {
    private val decoder = BarcodeDecoder()

    @Test
    fun decodesUprightEan13() {
        val code = "8076800195057"
        val frame = renderBarcode(code, BarcodeFormat.EAN_13, width = 640, height = 480)
        assertThat(decoder.decode(frame, width = 640, height = 480, rotationDegrees = 0)).isEqualTo(code)
    }

    @Test
    fun decodesPortraitSensorRotatedEan13() {
        val code = "8000500310427"
        // Simulate a 640x480 landscape sensor frame (rotationDegrees = 90) seeing a horizontal barcode
        // held in front of a portrait screen: bars run horizontally in raw sensor space.
        val upright = renderBarcode(code, BarcodeFormat.EAN_13, width = 480, height = 640)
        val sensorLandscape = rotateCounterClockwise90(upright, width = 480, height = 640)
        assertThat(decoder.decode(sensorLandscape, width = 640, height = 480, rotationDegrees = 90)).isEqualTo(code)
    }

    @Test
    fun decodesUpcAAndEan8AcrossRepeatedFrames() {
        val upcA = "036000291452"
        val ean8 = "96385074"
        val upcFrame = renderBarcode(upcA, BarcodeFormat.UPC_A, width = 640, height = 480)
        val ean8Frame = renderBarcode(ean8, BarcodeFormat.EAN_8, width = 640, height = 480)
        assertThat(decoder.decode(upcFrame, width = 640, height = 480, rotationDegrees = 0)).isEqualTo(upcA)
        assertThat(decoder.decode(ean8Frame, width = 640, height = 480, rotationDegrees = 0)).isEqualTo(ean8)
    }

    @Test
    fun returnsNullOnBlankAndInvalidFrames() {
        val blank = ByteArray(640 * 480) { 240.toByte() }
        assertThat(decoder.decode(blank, width = 640, height = 480, rotationDegrees = 90)).isNull()
        assertThat(decoder.decode(ByteArray(10), width = 640, height = 480, rotationDegrees = 0)).isNull()
        assertThat(decoder.decode(ByteArray(0), width = 0, height = 0, rotationDegrees = 0)).isNull()
    }

    private fun renderBarcode(
        contents: String,
        format: BarcodeFormat,
        width: Int,
        height: Int,
    ): ByteArray {
        val barWidth = (width * 0.55).toInt()
        val barHeight = (height * 0.25).toInt()
        val matrix = MultiFormatWriter().encode(contents, format, barWidth, barHeight)
        val out = ByteArray(width * height) { 245.toByte() }
        val offsetX = (width - barWidth) / 2
        val offsetY = (height - barHeight) / 2
        for (y in 0 until barHeight) {
            for (x in 0 until barWidth) {
                if (matrix.get(x, y)) {
                    out[(offsetY + y) * width + (offsetX + x)] = 15.toByte()
                }
            }
        }
        return out
    }

    /** Inverse of a 90° clockwise rotation, turning a portrait (w×h) image into a landscape (h×w) sensor frame. */
    private fun rotateCounterClockwise90(
        src: ByteArray,
        width: Int,
        height: Int,
    ): ByteArray {
        val dst = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dstX = y
                val dstY = width - 1 - x
                dst[dstY * height + dstX] = src[y * width + x]
            }
        }
        return dst
    }
}
