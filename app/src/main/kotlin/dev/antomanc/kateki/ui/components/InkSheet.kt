package dev.antomanc.kateki.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val DismissDistance = 90.dp
private val SheetShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)

/**
 * Bottom sheet drawn in the same window as the screen (no dialog), so it can cover one pane on
 * a foldable. Drag the handle down more than 90 dp, tap the scrim, or press back to close.
 */
@Composable
fun InkSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String,
    modifier: Modifier = Modifier,
    topInset: Dp = 150.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = KatekiTheme.colors
    BackHandler(enabled = visible, onBack = onDismiss)
    BoxWithConstraints(modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(Motion.settle()), exit = fadeOut(Motion.settle())) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(colors.scrim.copy(alpha = colors.scrim.alpha * 0.15f), colors.scrim)))
                    .clickable(interactionSource = null, indication = null, onClickLabel = dismissLabel, onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible,
            enter = slideInVertically(Motion.settle()) { it },
            exit = slideOutVertically(Motion.settle()) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val scope = rememberCoroutineScope()
            val drag = remember { Animatable(0f) }
            val dismissPx = with(LocalDensity.current) { DismissDistance.toPx() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight - topInset)
                    .offset { IntOffset(0, drag.value.roundToInt()) }
                    .shadow(24.dp, SheetShape, ambientColor = colors.shade, spotColor = colors.shade)
                    .clip(SheetShape)
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, SheetShape)
                    // Taps on the sheet must not fall through to the scrim behind it.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state =
                                rememberDraggableState { delta ->
                                    scope.launch { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) }
                                },
                            onDragStopped = {
                                if (drag.value > dismissPx) onDismiss()
                                drag.animateTo(0f, Motion.settle())
                            },
                        ).semantics {
                            contentDescription = dismissLabel
                            onClick(dismissLabel) {
                                onDismiss()
                                true
                            }
                        }.padding(top = 10.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colors.rule),
                    )
                }
                content()
            }
        }
    }
}
