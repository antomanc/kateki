package dev.antomanc.kateki.ui.camera

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Size for both translations before a code arrives. A line break must not move the lens. */
@Composable
internal fun CameraGuide(label: Boolean) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val measure = rememberTextMeasurer()
    val titles = listOf(stringResource(R.string.camera_title), stringResource(R.string.camera_label_title))
    val help = listOf(stringResource(R.string.camera_body), stringResource(R.string.camera_label_body))
    val mode = if (label) 1 else 0
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = Constraints(maxWidth = constraints.maxWidth)
        val tallest =
            titles.indices.maxOf {
                measure.measure(titles[it], type.titleItalic, constraints = width).size.height +
                    measure.measure(help[it], type.small, constraints = width).size.height
            }
        val slot = with(LocalDensity.current) { tallest.toDp() + 18.dp }
        Column(Modifier.fillMaxWidth().heightIn(min = slot).liftInk(mode)) {
            Text(titles[mode], style = type.titleItalic, color = colors.ink, modifier = Modifier.semantics { heading() })
            Text(help[mode], style = type.small, color = colors.inkSecondary, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        }
    }
}

@Composable
internal fun cameraActionHeight(width: Int): Dp {
    val measure = rememberTextMeasurer()
    val style = KatekiTheme.type.small
    val density = LocalDensity.current
    val pad = with(density) { 24.dp.roundToPx() }
    val half = (width - with(density) { 4.dp.roundToPx() }) / 2

    fun height(text: String, space: Int) =
        measure.measure(text, style, constraints = Constraints(maxWidth = (space - pad).coerceAtLeast(1))).size.height
    val max =
        maxOf(
            height(stringResource(R.string.camera_scan_label), half),
            height(stringResource(R.string.camera_keep_scanning), half),
            height(stringResource(R.string.camera_back_to_scanning), width),
            height(stringResource(R.string.camera_open_settings), width),
        )
    return with(density) { maxOf(48.dp, max.toDp() + 18.dp) }
}

/** Quiet registration marks for a flat nutrition table. The image is never cropped here. */
@Composable
internal fun LabelCorners(active: Boolean, modifier: Modifier = Modifier) {
    val colors = KatekiTheme.colors
    val focus by animateFloatAsState(
        if (active) 1f else 0f,
        if (LocalReducedMotion.current) snap() else Motion.ease(320),
        label = "label focus",
    )
    Canvas(modifier) {
        if (focus <= 0f) return@Canvas
        val reach = minOf(20.dp.toPx(), size.minDimension / 9f) * focus
        val x = size.width * (.04f + .06f * focus)
        val y = size.height * (.10f + .09f * focus)

        fun corner(origin: Offset, dx: Float, dy: Float) {
            val ink = colors.onViewfinder.copy(alpha = .92f * focus)
            val edge = colors.viewfinder.copy(alpha = .5f * focus)
            val h = origin + Offset(dx, 0f)
            val v = origin + Offset(0f, dy)
            drawLine(edge, origin, h, 3.dp.toPx())
            drawLine(edge, origin, v, 3.dp.toPx())
            drawLine(ink, origin, h, 1.5.dp.toPx())
            drawLine(ink, origin, v, 1.5.dp.toPx())
        }
        corner(Offset(x, y), reach, reach)
        corner(Offset(size.width - x, y), -reach, reach)
        corner(Offset(x, size.height - y), reach, -reach)
        corner(Offset(size.width - x, size.height - y), -reach, -reach)
    }
}

/** The scan follows the frame, leaving the camera controls and viewfinder stationary. */
@Composable
internal fun ScanSweep(modifier: Modifier = Modifier) {
    val ink = KatekiTheme.colors.onViewfinder
    val still = LocalReducedMotion.current
    val position by if (still) {
        androidx.compose.runtime.rememberUpdatedState(0.5f)
    } else {
        rememberInfiniteTransition(label = "scan").animateFloat(
            initialValue = 0.22f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse),
            label = "scan position",
        )
    }
    Canvas(modifier) {
        val y = size.height * position
        val start = Offset(size.width * 0.12f, y)
        val end = Offset(size.width * 0.88f, y)
        drawLine(ink.copy(alpha = 0.16f), start, end, 6.dp.toPx())
        drawLine(ink, start, end, 1.5.dp.toPx())
    }
}
