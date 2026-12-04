package dev.antomanc.kateki.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.TypedValue
import androidx.core.graphics.createBitmap
import dev.antomanc.kateki.R
import kotlin.math.ceil

/**
 * The hero line ("1.352 kcal left") as two same-sized white masks, the numeral in Newsreader
 * Display Light and the unit in Inter on its baseline. A widget cannot load the app's fonts, so
 * the line is drawn here and tinted in place, one mask per colour.
 */
internal class HeroLine(
    val numeral: Bitmap,
    val unit: Bitmap,
)

private const val NUMERAL_TRACKING = -0.025f
private const val GAP_DP = 8f
private const val MIN_SCALE = 0.6f
private const val SCALE_STEP = 0.05f

/** Shrinks the line, down to [MIN_SCALE], until it fits [maxWidthPx]. */
internal fun heroLine(
    context: Context,
    numeral: String,
    unit: String,
    numeralSp: Float,
    unitSp: Float,
    maxWidthPx: Int,
): HeroLine {
    var scale = 1f
    while (true) {
        val line = layout(context, numeral, unit, numeralSp * scale, unitSp * scale)
        if (line.width <= maxWidthPx || scale <= MIN_SCALE) return line.draw(context)
        scale -= SCALE_STEP
    }
}

private class Layout(
    private val numeral: String,
    private val unit: String,
    private val numeralPaint: Paint,
    private val unitPaint: Paint,
    gap: Float,
) {
    private val unitX = numeralPaint.measureText(numeral) + gap
    val width = ceil(unitX + unitPaint.measureText(unit)).toInt()
    private val numeralBounds = bounds(numeralPaint, numeral)
    private val unitBounds = bounds(unitPaint, unit)
    private val baseline = -minOf(numeralBounds.top, unitBounds.top) + 1
    private val height = baseline + maxOf(numeralBounds.bottom, unitBounds.bottom, 0) + 1

    fun draw(context: Context): HeroLine {
        val density = context.resources.displayMetrics.densityDpi
        val numeralMask = createBitmap(width, height).apply { this.density = density }
        val unitMask = createBitmap(width, height).apply { this.density = density }
        Canvas(numeralMask).drawText(numeral, 0f, baseline.toFloat(), numeralPaint)
        Canvas(unitMask).drawText(unit, unitX, baseline.toFloat(), unitPaint)
        return HeroLine(numeralMask, unitMask)
    }

    private fun bounds(
        paint: Paint,
        text: String,
    ) = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
}

private fun layout(
    context: Context,
    numeral: String,
    unit: String,
    numeralSp: Float,
    unitSp: Float,
): Layout {
    val resources = context.resources
    val metrics = resources.displayMetrics

    fun paint(
        font: Int,
        sp: Float,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(font)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
        color = Color.WHITE
    }
    return Layout(
        numeral = numeral,
        unit = unit,
        numeralPaint = paint(R.font.newsreader_display_light, numeralSp).apply { letterSpacing = NUMERAL_TRACKING },
        unitPaint = paint(R.font.inter_regular, unitSp),
        gap = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, GAP_DP, metrics),
    )
}
