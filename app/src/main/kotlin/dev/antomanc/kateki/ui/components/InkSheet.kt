package dev.antomanc.kateki.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Show the day heading (10dp inset + 48dp controls), never half of the budget below it. */
internal val HeadingPeek = 58.dp

private val DismissDistance = 96.dp
private val PredictiveBackTravel = 72.dp

/** A downward fling faster than this closes the sheet wherever it is released. */
private val DismissVelocity = 1_100.dp
private val SheetCorner = 22.dp
private val SheetShape = RoundedCornerShape(topStart = SheetCorner, topEnd = SheetCorner)

private fun DrawScope.drawTopEdge(
    color: Color,
    radius: Float,
    stroke: Float,
) {
    val inset = stroke / 2
    val path =
        Path().apply {
            moveTo(inset, radius * 2)
            lineTo(inset, radius)
            arcTo(Rect(inset, inset, radius * 2 - inset, radius * 2 - inset), 180f, 90f, false)
            lineTo(size.width - radius, inset)
            arcTo(Rect(size.width - radius * 2 + inset, inset, size.width - inset, radius * 2 - inset), 270f, 90f, false)
            lineTo(size.width - inset, radius * 2)
        }
    drawPath(path, Brush.verticalGradient(0f to color, 1f to color.copy(alpha = 0f), endY = radius * 2), style = Stroke(stroke))
}

/**
 * Bottom sheet drawn in the same window as the screen (no dialog), so it can cover one pane on
 * a foldable. To close: pull it down from anywhere (content scrolled to the top first) past
 * 96 dp or with a quick downward fling, tap the scrim, or use predictive back.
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
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val density = LocalDensity.current
    val still = LocalReducedMotion.current
    val backTravelPx = if (still) 0f else with(density) { PredictiveBackTravel.toPx() }
    val backOffset = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible && backOffset.value != 0f) backOffset.snapTo(0f)
    }

    PredictiveBackHandler(enabled = visible) { progress ->
        try {
            progress.collect { event ->
                backOffset.snapTo(event.progress * backTravelPx)
            }
            dismiss()
        } catch (e: CancellationException) {
            scope.launch { if (still) backOffset.snapTo(0f) else backOffset.animateTo(0f, Motion.settle()) }
            throw e
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        InkScrim(visible, onDismiss, dismissLabel)
        val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        val safeTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val headroom = sheetHeadroom(maxHeight, keyboard, topInset, safeTop)
        AnimatedVisibility(
            visible,
            enter = if (still) EnterTransition.None else slideInVertically(Motion.settle()) { it },
            exit = if (still) ExitTransition.None else slideOutVertically(Motion.ease(SHEET_EXIT_MS)) { it },
            modifier = Modifier.align(Alignment.BottomCenter).releaseFocusOnExit(visible),
        ) {
            val drag = remember { Animatable(0f) }
            val dismissPx = with(density) { DismissDistance.toPx() }
            val dismissVelocityPx = with(density) { DismissVelocity.toPx() }

            // Release: close past the distance or on a downward fling, otherwise spring back.
            // A closing sheet keeps its offset and slides out from where the finger left it.
            suspend fun release(velocity: Float) {
                if (drag.value > 0f && (drag.value > dismissPx || velocity > dismissVelocityPx)) {
                    dismiss()
                } else {
                    if (still) drag.snapTo(0f) else drag.animateTo(0f, Motion.settle())
                }
            }

            fun pull(delta: Float) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) { drag.snapTo((drag.value + delta).coerceAtLeast(0f)) }
            }
            val nestedScroll =
                remember(still, density) {
                    object : NestedScrollConnection {
                        // Pushing a pulled-down sheet back up moves the sheet before the content scrolls.
                        override fun onPreScroll(
                            available: Offset,
                            source: NestedScrollSource,
                        ): Offset {
                            if (available.y >= 0f || drag.value <= 0f) return Offset.Zero
                            val consumed = available.y.coerceAtLeast(-drag.value)
                            pull(consumed)
                            return Offset(0f, consumed)
                        }

                        // Pulling down once the content is at its top moves the sheet.
                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource,
                        ): Offset {
                            if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                            pull(available.y)
                            return Offset(0f, available.y)
                        }

                        override suspend fun onPreFling(available: Velocity): Velocity {
                            if (drag.value <= 0f) return Velocity.Zero
                            release(available.y)
                            return available
                        }
                    }
                }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight - headroom)
                    .offset { IntOffset(0, (drag.value + backOffset.value).roundToInt()) }
                    .shadow(24.dp, SheetShape, ambientColor = colors.shade, spotColor = colors.shade)
                    .clip(SheetShape)
                    .background(colors.sheet)
                    // Hairline on the curved top edge only: side borders would run into the
                    // rounded corners of the display and look cut off.
                    .drawWithContent {
                        drawContent()
                        drawTopEdge(colors.rule, SheetCorner.toPx(), 1.dp.toPx())
                    }
                    // Rides above the keyboard so fields at the bottom of the sheet stay visible.
                    .imePadding()
                    .nestedScroll(nestedScroll)
                    // Parts of the sheet that do not scroll (handle, header) drag it directly.
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta -> pull(delta) },
                        onDragStopped = { velocity -> release(velocity) },
                    )
                    // Taps on the sheet must not fall through to the scrim behind it.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .semantics {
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

/** The IME inset itself is consumed by imePadding. Sacrifice the decorative gap, not the form. */
internal fun sheetHeadroom(height: Dp, keyboard: Dp, requested: Dp, safeTop: Dp): Dp {
    val available = (height - keyboard).coerceAtLeast(0.dp)
    return (available - 400.dp).coerceIn(safeTop, safeTop + requested.coerceAtLeast(0.dp)).coerceAtMost(available)
}
