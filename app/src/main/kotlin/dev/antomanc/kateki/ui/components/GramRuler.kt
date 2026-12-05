package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

private val GramSpacing = 6.dp
private const val MAJOR_STEP = 10
private const val MEDIUM_STEP = 5
private const val FINE_CEILING = 25f
private const val MEDIUM_CEILING = 100f
private const val MAX_GRAMS = 2000f
private const val MAJOR_ALPHA = 0.75f
private const val MID_ALPHA = 0.38f
private const val MINOR_ALPHA = 0.16f
private const val FADE_EDGE = 0.18f

/**
 * Horizontal tick ruler replacing a slider for grams: drag or fling it, it settles adaptively
 * (1 g for [fineMode] / small amounts up to 25 g, 5 g up to 100 g, 10 g above), ticks a haptic
 * at every step crossed, and reports every whole gram so totals update on each frame.
 * Arrow keys move by 1 g (Shift: 10 g).
 */
@Composable
fun GramRuler(
    grams: Int,
    onGramsChange: (Int) -> Unit,
    onSettle: () -> Unit,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
    fineMode: Boolean = false,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val haptics = LocalInkHaptics.current
    val spacingPx = with(LocalDensity.current) { GramSpacing.toPx() }
    val value = remember { Animatable(grams.toFloat()).apply { updateBounds(0f, MAX_GRAMS) } }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val labelCache = remember(labelStyle) { HashMap<Int, TextLayoutResult>() }
    val change by rememberUpdatedState(onGramsChange)
    val settled by rememberUpdatedState(onSettle)
    val fine by rememberUpdatedState(fineMode)

    // Keep the ruler in sync when grams are updated externally (e.g. direct keyboard input).
    LaunchedEffect(grams) {
        if (!value.isRunning && value.value.roundToInt() != grams) {
            value.snapTo(grams.toFloat())
        }
    }

    LaunchedEffect(value) {
        var lastStep = floor(value.value / hapticStep(value.value, fine)).toInt()
        snapshotFlow { value.value.roundToInt() }
            .distinctUntilChanged()
            .drop(1)
            .collect { whole ->
                val step = floor(whole.toFloat() / hapticStep(whole.toFloat(), fine)).toInt()
                if (step != lastStep) {
                    haptics.tick()
                    lastStep = step
                }
                change(whole)
            }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                stateDescription = "${value.value.roundToInt()} g"
                progressBarRangeInfo = ProgressBarRangeInfo(value.value, 0f..MAX_GRAMS)
                setProgress(accessibilityLabel) { target ->
                    scope.launch { value.snapTo(target) }
                    true
                }
            }.onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = if (event.isShiftPressed) MAJOR_STEP else 1
                val delta =
                    when (event.key) {
                        Key.DirectionRight, Key.DirectionUp -> step
                        Key.DirectionLeft, Key.DirectionDown -> -step
                        else -> return@onKeyEvent false
                    }
                scope.launch {
                    value.snapTo(value.value.roundToInt().toFloat() + delta)
                    settled()
                }
                true
            }.focusable()
            .draggable(
                orientation = Orientation.Horizontal,
                // UNDISPATCHED keeps every drag step in order and finished before onDragStopped runs;
                // a late snapTo would otherwise cancel the settle animation and leave 213 g instead of 210 g.
                state =
                    rememberDraggableState { delta ->
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { value.snapTo(value.value - delta / spacingPx) }
                    },
                onDragStarted = { value.stop() },
                onDragStopped = { velocity ->
                    if (abs(velocity) > FLING_THRESHOLD) {
                        value.animateDecay(-velocity / spacingPx, exponentialDecay(frictionMultiplier = 2f))
                    }
                    value.animateTo(adaptiveSnap(value.value, fine), Motion.settle())
                    settled()
                },
            ).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val center = size.width / 2
        val current = value.value
        val span = (center / spacingPx).toInt() + 2
        for (g in (current.toInt() - span)..(current.toInt() + span)) {
            if (g < 0) continue
            val x = center + (g - current) * spacingPx
            val major = g % MAJOR_STEP == 0
            val mid = g % MEDIUM_STEP == 0
            val height =
                (
                    if (major) {
                        22
                    } else if (mid) {
                        14
                    } else {
                        8
                    }
                ).dp.toPx()
            val alpha =
                if (major) {
                    MAJOR_ALPHA
                } else if (mid) {
                    MID_ALPHA
                } else {
                    MINOR_ALPHA
                }
            drawRect(colors.ink.copy(alpha = alpha), Offset(x - 0.5.dp.toPx(), 6.dp.toPx()), Size(1.dp.toPx(), height))
            if (major) {
                val layout = labelCache.getOrPut(g) { measurer.measure(g.toString(), labelStyle) }
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 36.dp.toPx()))
            }
        }
        drawRect(colors.accent, Offset(center - 1.dp.toPx(), 2.dp.toPx()), Size(2.dp.toPx(), 34.dp.toPx()))
        fadeEdges()
    }
}

private const val FLING_THRESHOLD = 50f

internal fun adaptiveSnap(
    grams: Float,
    fineMode: Boolean,
): Float {
    val step =
        when {
            fineMode || grams <= FINE_CEILING -> 1
            grams <= MEDIUM_CEILING -> MEDIUM_STEP
            else -> MAJOR_STEP
        }
    return ((grams / step).roundToInt() * step).toFloat().coerceIn(0f, MAX_GRAMS)
}

private fun hapticStep(
    grams: Float,
    fineMode: Boolean,
): Int =
    when {
        fineMode || grams <= FINE_CEILING -> 1
        grams <= MEDIUM_CEILING -> MEDIUM_STEP
        else -> MAJOR_STEP
    }

/** Fades both ends of the ruler into the sheet, so ticks appear to scroll in from under the paper. */
private fun DrawScope.fadeEdges() {
    drawRect(
        Brush.horizontalGradient(
            0f to Color.Transparent,
            FADE_EDGE to Color.Black,
            1f - FADE_EDGE to Color.Black,
            1f to Color.Transparent,
        ),
        blendMode = BlendMode.DstIn,
    )
}
