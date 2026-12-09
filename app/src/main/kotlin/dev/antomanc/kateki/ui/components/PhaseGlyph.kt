package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val GlyphSize = 28.dp
private val GlyphStroke = 1.6.dp

/**
 * A 28 dp sparkline of a phase's shape, so strategies read at a glance in lists and pickers:
 * the inverse cut drops and flattens, the linear cut slopes, the mini-cut drops and stops,
 * maintenance holds inside its band, the bulks rise gently or steadily.
 */
@Composable
fun PhaseGlyph(
    strategy: PhaseStrategy,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val colors = KatekiTheme.colors
    Canvas(modifier.size(GlyphSize).describedAs(contentDescription)) {
        when (strategy) {
            PhaseStrategy.INVERSE_CUT -> {
                curve(colors, Offset(0.12f, 0.2f), Offset(0.3f, 0.66f), Offset(0.5f, 0.78f), Offset(0.88f, 0.8f))
            }

            PhaseStrategy.LINEAR_CUT -> {
                line(colors, Offset(0.14f, 0.22f), Offset(0.86f, 0.78f))
            }

            PhaseStrategy.MINI_CUT -> {
                line(colors, Offset(0.14f, 0.24f), Offset(0.56f, 0.74f))
                drawLine(
                    colors.inkSecondary,
                    at(0.78f, 0.26f),
                    at(0.78f, 0.78f),
                    strokeWidth = GlyphStroke.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            PhaseStrategy.DYNAMIC_MAINTENANCE -> {
                band(colors)
                line(colors, Offset(0.12f, 0.5f), Offset(0.88f, 0.5f))
            }

            PhaseStrategy.LEAN_BULK -> {
                curve(colors, Offset(0.12f, 0.74f), Offset(0.45f, 0.74f), Offset(0.66f, 0.6f), Offset(0.88f, 0.4f))
            }

            PhaseStrategy.MODERATE_BULK -> {
                line(colors, Offset(0.14f, 0.8f), Offset(0.86f, 0.2f))
            }
        }
    }
}

/** A diet break's glyph: a level plateau over a hatched pause. */
@Composable
fun DietBreakGlyph(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val colors = KatekiTheme.colors
    Canvas(modifier.size(GlyphSize).describedAs(contentDescription)) {
        drawHatch(Rect(at(0.12f, 0.5f), at(0.88f, 0.78f)), colors.rule)
        line(colors, Offset(0.12f, 0.5f), Offset(0.88f, 0.5f))
    }
}

private fun Modifier.describedAs(description: String?): Modifier =
    if (description == null) this else semantics { contentDescription = description }

/** A point on the glyph's unit square. */
private fun DrawScope.at(
    x: Float,
    y: Float,
) = Offset(x * size.width, y * size.height)

private fun DrawScope.at(unit: Offset) = at(unit.x, unit.y)

private fun DrawScope.line(
    colors: KatekiColors,
    from: Offset,
    to: Offset,
) = drawLine(colors.ink, at(from), at(to), strokeWidth = GlyphStroke.toPx(), cap = StrokeCap.Round)

private fun DrawScope.curve(
    colors: KatekiColors,
    from: Offset,
    control1: Offset,
    control2: Offset,
    to: Offset,
) {
    val start = at(from)
    val c1 = at(control1)
    val c2 = at(control2)
    val end = at(to)
    val path =
        Path().apply {
            moveTo(start.x, start.y)
            cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
        }
    drawPath(path, colors.ink, style = Stroke(GlyphStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Maintenance's tolerance band, a `track` wash around the line. */
private fun DrawScope.band(colors: KatekiColors) {
    val topLeft = at(0.08f, 0.34f)
    val bottomRight = at(0.92f, 0.66f)
    drawRect(colors.track, topLeft, Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y))
}
