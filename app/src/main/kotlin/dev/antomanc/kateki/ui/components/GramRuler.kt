package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.calculateTargetValue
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val GramSpacing = 6.dp
private val FlingThreshold = 600.dp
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
 * A drag settles to the nearest gram. A quick flick glides to an adaptive step, with 1 g
 * precision in [fineMode]. Arrow keys move by 1 g (Shift: 10 g).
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
    val density = LocalDensity.current
    val spacingPx = with(density) { GramSpacing.toPx() }
    val flingThresholdPx = with(density) { FlingThreshold.toPx() }
    val reducedMotion = LocalReducedMotion.current
    var position by remember { mutableFloatStateOf(grams.toFloat().coerceIn(0f, MAX_GRAMS)) }
    var dragging by remember { mutableStateOf(false) }
    val glide = remember { Animatable(0f) }
    val decay = remember { exponentialDecay<Float>(frictionMultiplier = 2f) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val labelCache = remember(labelStyle) { HashMap<Int, TextLayoutResult>() }
    val change by rememberUpdatedState(onGramsChange)
    val settled by rememberUpdatedState(onSettle)

    // Grams from the parent lag behind input while the diary recomputes its totals.
    LaunchedEffect(grams) {
        if (!dragging && !glide.isRunning) {
            position = grams.toFloat().coerceIn(0f, MAX_GRAMS)
        }
    }

    fun move(target: Float) {
        val previous = position.roundToInt()
        position = target.coerceIn(0f, MAX_GRAMS)
        val whole = position.roundToInt()
        if (previous == whole) return
        val step = hapticStep(whole.toFloat(), fineMode)
        if (previous / step != whole / step) haptics.tick()
        change(whole)
    }

    fun select(target: Float) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            glide.stop()
            move(target.coerceIn(0f, MAX_GRAMS).roundToInt().toFloat())
            settled()
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                val whole = position.roundToInt()
                contentDescription = accessibilityLabel
                stateDescription = "$whole g"
                progressBarRangeInfo = ProgressBarRangeInfo(whole.toFloat(), 0f..MAX_GRAMS)
                setProgress { target ->
                    select(target)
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
                select(position.roundToInt().toFloat() + delta)
                true
            }.focusable()
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta -> move(position - delta / spacingPx) },
                startDragImmediately = glide.isRunning,
                onDragStarted = {
                    dragging = true
                    glide.stop()
                },
                onDragStopped = { velocity ->
                    dragging = false
                    if (!reducedMotion && abs(velocity) >= flingThresholdPx) {
                        val projected = decay.calculateTargetValue(position, -velocity / spacingPx)
                        val target = adaptiveSnap(projected.coerceIn(0f, MAX_GRAMS), fineMode)
                        glide.snapTo(position)
                        glide.animateTo(target, Motion.settle()) { move(value) }
                    } else {
                        move(position.roundToInt().toFloat())
                    }
                    settled()
                },
            ).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val center = size.width / 2
        val current = position
        val span = (center / spacingPx).toInt() + 2
        val visibleTicks = (current.toInt() - span).coerceAtLeast(0)..(current.toInt() + span).coerceAtMost(MAX_GRAMS.toInt())
        for (g in visibleTicks) {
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

internal fun adaptiveSnap(
    grams: Float,
    fineMode: Boolean,
): Float {
    val step = hapticStep(grams, fineMode)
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
