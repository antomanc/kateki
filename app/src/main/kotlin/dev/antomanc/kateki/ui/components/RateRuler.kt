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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One step of the ruler: 0.05 % of body weight per week. */
private const val STEP_PCT = 0.05
private const val STEPS_PER_MAJOR = 2
private val StepSpacing = 18.dp
private const val MAJOR_ALPHA = 0.75f
private const val MINOR_ALPHA = 0.3f
private const val FADE_EDGE = 0.18f
private const val FLING_THRESHOLD = 50f
private const val FLING_FRICTION = 2.2f

/** The full scale Phase Setup offers, from the gentlest bulk to the steepest inverse-cut start. */
val RateRulerRange = 0.10..1.20

/**
 * The weekly rate as a horizontal tick ruler, `%` of body weight per week in 0.05 steps: a sibling
 * of [WeightRuler] and [GramRuler] with the same drag, fling and settle, mono labels every 0.10,
 * the Seal Vermilion marker at the centre, and a haptic tick per step. [range] narrows the scale
 * to what a strategy allows (a bulk stops at 0.50).
 */
@Composable
fun RateRuler(
    ratePct: Double,
    onRateChange: (Double) -> Unit,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Double> = RateRulerRange,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptics = LocalInkHaptics.current
    val spacingPx = with(LocalDensity.current) { StepSpacing.toPx() }
    val minSteps = toSteps(range.start).toFloat()
    val maxSteps = toSteps(range.endInclusive).toFloat()
    val value = remember { Animatable(toSteps(ratePct).toFloat().coerceIn(minSteps, maxSteps)) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val labels =
        remember(measurer, colors.inkSecondary, type.rulerLabel) { LabelCache(measurer, type.rulerLabel.copy(color = colors.inkSecondary)) }
    val change by rememberUpdatedState(onRateChange)

    LaunchedEffect(minSteps, maxSteps) {
        value.updateBounds(minSteps, maxSteps)
        if (value.value !in minSteps..maxSteps) value.snapTo(value.value.coerceIn(minSteps, maxSteps))
    }

    LaunchedEffect(ratePct) {
        val target = toSteps(ratePct).toFloat().coerceIn(minSteps, maxSteps)
        if (!value.isRunning && abs(value.value - target) >= 0.5f) value.snapTo(target)
    }

    LaunchedEffect(value) {
        snapshotFlow { value.value.roundToInt() }
            .distinctUntilChanged()
            .drop(1)
            .collect { steps ->
                haptics.tick()
                change(steps * STEP_PCT)
            }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                stateDescription = "${formats.decimal2(value.value.roundToInt() * STEP_PCT)} %"
                progressBarRangeInfo =
                    ProgressBarRangeInfo(value.value, minSteps..maxSteps, steps = (maxSteps - minSteps).roundToInt() - 1)
                setProgress(accessibilityLabel) { target ->
                    scope.launch { value.snapTo(target.roundToInt().toFloat().coerceIn(minSteps, maxSteps)) }
                    true
                }
            }.focusable()
            .draggable(
                orientation = Orientation.Horizontal,
                state =
                    rememberDraggableState { delta ->
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            value.snapTo((value.value - delta / spacingPx).coerceIn(minSteps, maxSteps))
                        }
                    },
                onDragStarted = { value.stop() },
                onDragStopped = { velocity ->
                    if (abs(velocity) > FLING_THRESHOLD) {
                        value.animateDecay(-velocity / spacingPx, exponentialDecay(frictionMultiplier = FLING_FRICTION))
                    }
                    val settled = value.value.roundToInt().toFloat()
                    value.animateTo(settled.coerceIn(minSteps, maxSteps), Motion.settle())
                },
            ).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val center = size.width / 2f
        val current = value.value
        val span = (center / spacingPx).toInt() + 2
        val first = (current.toInt() - span).coerceAtLeast(minSteps.toInt())
        val last = (current.toInt() + span).coerceAtMost(maxSteps.toInt())
        for (step in first..last) {
            val x = center + (step - current) * spacingPx
            val major = step % STEPS_PER_MAJOR == 0
            val height = (if (major) 22 else 12).dp.toPx()
            val alpha = if (major) MAJOR_ALPHA else MINOR_ALPHA
            drawRect(colors.ink.copy(alpha = alpha), Offset(x - 0.5.dp.toPx(), 6.dp.toPx()), Size(1.dp.toPx(), height))
            if (major) {
                val layout = labels.measure(String.format(formats.locale, "%.1f", step * STEP_PCT))
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 36.dp.toPx()))
            }
        }
        drawRect(colors.accent, Offset(center - 1.dp.toPx(), 2.dp.toPx()), Size(2.dp.toPx(), 34.dp.toPx()))
        fadeRateEdges()
    }
}

/** A rate in whole ruler steps: 0.35 % is 7. */
private fun toSteps(ratePct: Double): Int = (ratePct / STEP_PCT).roundToInt()

private fun DrawScope.fadeRateEdges() {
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
