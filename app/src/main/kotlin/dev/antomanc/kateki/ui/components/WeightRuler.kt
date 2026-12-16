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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.format.LocalUnits
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val TenthSpacing = 8.dp
private const val TENTHS_PER_KG = 10
private const val HALF_KG_TENTHS = 5
private const val MIN_TENTHS = 300.0
private const val MAX_TENTHS = 2200.0
private const val MAJOR_ALPHA = 0.75f
private const val MID_ALPHA = 0.38f
private const val MINOR_ALPHA = 0.16f
private const val FADE_EDGE = 0.18f
private const val FLING_THRESHOLD = 50f

/**
 * Decimal horizontal tick ruler for body weight (`0.1 kg` steps), sharing the exact tactile
 * physics and ink aesthetic of the other rulers so morning weigh-ins take under 2 seconds.
 */
@Composable
fun WeightRuler(
    weightKg: Double,
    onWeightChange: (Double) -> Unit,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val haptics = LocalInkHaptics.current
    val spacingPx = with(LocalDensity.current) { TenthSpacing.toPx() }
    val unit = LocalUnits.current.weight
    val minimum = kotlin.math.ceil(unit.display(MIN_TENTHS)).toFloat()
    val maximum = kotlin.math.floor(unit.display(MAX_TENTHS)).toFloat()
    val initialTenths = (unit.display(weightKg) * TENTHS_PER_KG).roundToInt().toFloat().coerceIn(minimum, maximum)
    val value = remember(unit) { Animatable(initialTenths).apply { updateBounds(minimum, maximum) } }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val labelCache = remember(labelStyle) { HashMap<Int, TextLayoutResult>() }
    val change by rememberUpdatedState(onWeightChange)

    LaunchedEffect(weightKg) {
        val targetTenths = (unit.display(weightKg) * TENTHS_PER_KG).roundToInt().toFloat().coerceIn(minimum, maximum)
        if (!value.isRunning && abs(value.value - targetTenths) >= 0.5f) {
            value.snapTo(targetTenths)
        }
    }

    LaunchedEffect(value) {
        snapshotFlow { value.value.roundToInt() }
            .distinctUntilChanged()
            .drop(1)
            .collect { tenths ->
                haptics.tick()
                change(unit.toKg(tenths / TENTHS_PER_KG.toDouble()))
            }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                val kg = value.value.roundToInt() / TENTHS_PER_KG.toDouble()
                stateDescription = "$kg ${unit.symbol}"
                progressBarRangeInfo = ProgressBarRangeInfo(value.value, minimum..maximum)
                setProgress(accessibilityLabel) { target ->
                    scope.launch { value.snapTo(target.coerceIn(minimum, maximum)) }
                    true
                }
            }.focusable()
            .draggable(
                orientation = Orientation.Horizontal,
                state =
                    rememberDraggableState { delta ->
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            value.snapTo((value.value - delta / spacingPx).coerceIn(minimum, maximum))
                        }
                    },
                onDragStarted = { value.stop() },
                onDragStopped = { velocity ->
                    if (abs(velocity) > FLING_THRESHOLD) {
                        value.animateDecay(-velocity / spacingPx, exponentialDecay(frictionMultiplier = 2.2f))
                    }
                    value.animateTo(
                        value.value
                            .roundToInt()
                            .toFloat()
                            .coerceIn(minimum, maximum),
                        Motion.settle(),
                    )
                },
            ).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val center = size.width / 2f
        val current = value.value
        val span = (center / spacingPx).toInt() + 2
        val minTick = (current.toInt() - span).coerceAtLeast(minimum.toInt())
        val maxTick = (current.toInt() + span).coerceAtMost(maximum.toInt())
        for (tenth in minTick..maxTick) {
            val x = center + (tenth - current) * spacingPx
            val major = tenth % TENTHS_PER_KG == 0
            val mid = tenth % HALF_KG_TENTHS == 0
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
                val wholeKg = tenth / TENTHS_PER_KG
                val layout = labelCache.getOrPut(wholeKg) { measurer.measure(wholeKg.toString(), labelStyle) }
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 36.dp.toPx()))
            }
        }
        drawRect(colors.accent, Offset(center - 1.dp.toPx(), 2.dp.toPx()), Size(2.dp.toPx(), 34.dp.toPx()))
        fadeWeightEdges()
    }
}

private fun DrawScope.fadeWeightEdges() {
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
