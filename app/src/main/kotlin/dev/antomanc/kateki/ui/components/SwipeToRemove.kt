package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val REMOVE_FRACTION = 0.35f
private const val REMOVE_VELOCITY = 2_400f
private const val REVEAL_ALPHA_MIN = 0.06f
private const val REVEAL_ALPHA_MAX = 0.16f
private const val TRASH_MIN_SCALE = 0.7f

/**
 * Swipe left to remove, the one removal gesture of the app (ingredients and meals). The row
 * slides over [surface]; behind it a rounded error tint grows over the uncovered strip and a
 * trash mark fades in. Past 35 % of the width (or on a quick fling) it arms with a haptic, and
 * releasing commits: the row slides out and [onRemove] runs. Screen readers get [removeLabel]
 * as a custom action instead of the gesture.
 */
@Composable
fun SwipeToRemove(
    onRemove: () -> Unit,
    removeLabel: String,
    surface: Color,
    modifier: Modifier = Modifier,
    trashEndPadding: Dp = 22.dp,
    revealInset: Dp = 4.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = KatekiTheme.colors
    val still = dev.antomanc.kateki.ui.theme.LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val haptics = LocalInkHaptics.current
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    var armed by remember { mutableStateOf(false) }
    val threshold = width * REMOVE_FRACTION
    Box(
        modifier
            .fillMaxWidth()
            .onSizeChanged { width = it.width }
            // The row slides out to the left of these bounds: clip it, or its trailing edge
            // would show in the gutter beside the tint as it leaves.
            .clipToBounds()
            .drawBehind {
                // Only the strip the row uncovers is tinted, as a rounded pill: no hard edges
                // against the hairlines above and below.
                val revealed = -offset.value
                if (revealed > 0f) {
                    val progress = (revealed / threshold).coerceIn(0f, 1f)
                    val inset = revealInset.toPx()
                    drawRoundRect(
                        color = colors.error.copy(alpha = REVEAL_ALPHA_MIN + (REVEAL_ALPHA_MAX - REVEAL_ALPHA_MIN) * progress),
                        topLeft = Offset(size.width - revealed, inset),
                        size = Size(revealed - inset, size.height - inset * 2),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                    )
                }
            },
    ) {
        Icon(
            InkIcons.Trash,
            contentDescription = null,
            tint = colors.error,
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = trashEndPadding)
                    .size(20.dp)
                    .graphicsLayer {
                        val progress = (-offset.value / threshold).coerceIn(0f, 1f)
                        alpha = progress
                        scaleX = TRASH_MIN_SCALE + (1f - TRASH_MIN_SCALE) * progress
                        scaleY = scaleX
                    },
        )
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .fillMaxWidth()
                .background(surface)
                .draggable(
                    enabled = enabled,
                    orientation = Orientation.Horizontal,
                    // UNDISPATCHED keeps drag steps ordered and done before onDragStopped decides.
                    state =
                        rememberDraggableState { delta ->
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offset.snapTo((offset.value + delta).coerceIn(-width.toFloat(), 0f))
                                val past = -offset.value > threshold
                                if (past != armed) {
                                    armed = past
                                    if (past) haptics.confirm()
                                }
                            }
                        },
                    onDragStopped = { velocity ->
                        if (armed || velocity < -REMOVE_VELOCITY) {
                            if (still) offset.snapTo(-width.toFloat()) else offset.animateTo(-width.toFloat(), Motion.settle())
                            onRemove()
                        } else {
                            if (still) offset.snapTo(0f) else offset.animateTo(0f, Motion.settle())
                        }
                        armed = false
                    },
                ).semantics {
                    if (enabled) {
                        customActions =
                            listOf(
                                CustomAccessibilityAction(removeLabel) {
                                    onRemove()
                                    true
                                },
                            )
                    }
                },
            content = content,
        )
    }
}
