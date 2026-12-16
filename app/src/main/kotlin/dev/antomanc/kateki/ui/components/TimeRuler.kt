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
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.roundToInt

private val SlotSpacing = 10.dp
private val FlingThreshold = 300.dp
private const val STEP_MINUTES = 5
private const val MINUTES_PER_HOUR = 60
private const val SLOTS_PER_HOUR = 12
private const val SLOTS_PER_HALF_HOUR = 6
private const val MIN_SLOT = 0f
private const val MAX_SLOT_INT = 287
private const val MAX_SLOT = 287f
private const val MAX_MINUTES_OF_DAY = 1435f
private const val MAJOR_ALPHA = 0.75f
private const val MID_ALPHA = 0.38f
private const val MINOR_ALPHA = 0.16f
private const val FADE_EDGE = 0.18f
private const val FLING_FRICTION = 1.8f

/**
 * Horizontal tick ruler for time of day (`00:00`..`23:55` in 5-minute steps), sharing the drag,
 * fling, haptics, faded-edge, and Seal Vermilion marker language of the other rulers. Arrow keys step
 * by 5 minutes (Shift: 60 minutes).
 */
@Composable
fun TimeRuler(
    time: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    accessibilityLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val haptics = LocalInkHaptics.current
    val density = LocalDensity.current
    val spacingPx = with(density) { SlotSpacing.toPx() }
    val flingThresholdPx = with(density) { FlingThreshold.toPx() }
    val reducedMotion = LocalReducedMotion.current
    var position by remember { mutableFloatStateOf(timeToSlot(time)) }
    var dragging by remember { mutableStateOf(false) }
    val glide = remember { Animatable(0f) }
    val decay = remember { exponentialDecay<Float>(frictionMultiplier = FLING_FRICTION) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(colors.inkSecondary, type.rulerLabel) { type.rulerLabel.copy(color = colors.inkSecondary) }
    val labelCache = remember(labelStyle, formats.locale) { HashMap<Int, TextLayoutResult>() }
    val currentTime by rememberUpdatedState(time)
    val change by rememberUpdatedState(onTimeChange)

    LaunchedEffect(time) {
        if (!dragging && !glide.isRunning) {
            position = timeToSlot(time)
        }
    }

    fun move(
        target: Float,
        snapOddMinutes: Boolean = false,
    ) {
        val previous = position.roundToInt().coerceIn(0, MAX_SLOT_INT)
        position = target.coerceIn(MIN_SLOT, MAX_SLOT)
        val whole = position.roundToInt().coerceIn(0, MAX_SLOT_INT)
        val next = slotToLocalTime(whole)
        if (previous != whole || (snapOddMinutes && next != currentTime)) {
            haptics.tick()
            change(next)
        }
    }

    fun selectSlot(targetSlot: Float) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            glide.stop()
            move(targetSlot.roundToInt().toFloat(), snapOddMinutes = true)
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                val whole = position.roundToInt().coerceIn(0, MAX_SLOT_INT)
                val minutes = (whole * STEP_MINUTES).toFloat()
                contentDescription = accessibilityLabel
                stateDescription = formats.time(currentTime)
                progressBarRangeInfo = ProgressBarRangeInfo(minutes, 0f..MAX_MINUTES_OF_DAY)
                setProgress { targetMinutes ->
                    selectSlot(targetMinutes / STEP_MINUTES)
                    true
                }
            }.onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = if (event.isShiftPressed) SLOTS_PER_HOUR else 1
                val delta =
                    when (event.key) {
                        Key.DirectionRight, Key.DirectionUp -> step
                        Key.DirectionLeft, Key.DirectionDown -> -step
                        else -> return@onKeyEvent false
                    }
                selectSlot(position.roundToInt().toFloat() + delta)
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
                        val target = projected.roundToInt().toFloat().coerceIn(MIN_SLOT, MAX_SLOT)
                        glide.snapTo(position)
                        glide.animateTo(target, Motion.settle()) { move(value) }
                        move(target, snapOddMinutes = true)
                    } else {
                        move(position.roundToInt().toFloat(), snapOddMinutes = true)
                    }
                },
            ).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val center = size.width / 2f
        val current = position
        val span = (center / spacingPx).toInt() + 2
        val visibleTicks = (current.toInt() - span).coerceAtLeast(0)..(current.toInt() + span).coerceAtMost(MAX_SLOT_INT)
        for (slot in visibleTicks) {
            val x = center + (slot - current) * spacingPx
            val major = slot % SLOTS_PER_HOUR == 0
            val mid = slot % SLOTS_PER_HALF_HOUR == 0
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
                val hour = slot / SLOTS_PER_HOUR
                val layout = labelCache.getOrPut(hour) { measurer.measure(formats.time(LocalTime.of(hour, 0)), labelStyle) }
                drawText(layout, topLeft = Offset(x - layout.size.width / 2f, 36.dp.toPx()))
            }
        }
        drawRect(colors.accent, Offset(center - 1.dp.toPx(), 2.dp.toPx()), Size(2.dp.toPx(), 34.dp.toPx()))
        fadeTimeEdges()
    }
}

internal fun timeToSlot(time: LocalTime): Float =
    ((time.hour * MINUTES_PER_HOUR + time.minute) / STEP_MINUTES.toFloat()).coerceIn(MIN_SLOT, MAX_SLOT)

internal fun slotToLocalTime(slot: Int): LocalTime {
    val clamped = slot.coerceIn(0, MAX_SLOT_INT)
    val totalMinutes = clamped * STEP_MINUTES
    return LocalTime.of(totalMinutes / MINUTES_PER_HOUR, totalMinutes % MINUTES_PER_HOUR)
}

private fun DrawScope.fadeTimeEdges() {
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
