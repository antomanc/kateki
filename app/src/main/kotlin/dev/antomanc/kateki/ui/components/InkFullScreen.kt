package dev.antomanc.kateki.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val PredictiveBackSlide = 56.dp
private const val ENTER_SLIDE_DIVISOR = 16
private const val EXIT_DURATION_MS = 200

/**
 * Full-screen paper surface for focused flows (Quick-Add, Onboarding, Phase flows).
 * Owns the full viewport with no drag-to-dismiss gesture competing against vertical lists,
 * horizontal controls, or the soft keyboard.
 */
@Composable
fun InkFullScreen(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    applyStatusBarsPadding: Boolean = true,
    applyImePadding: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = KatekiTheme.colors
    val still = LocalReducedMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    val backTravelPx = if (still) 0f else with(density) { PredictiveBackSlide.toPx() }
    val backOffset = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible && backOffset.value != 0f) backOffset.snapTo(0f)
    }

    PredictiveBackHandler(enabled = visible && backEnabled) { progress ->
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

    AnimatedVisibility(
        visible = visible,
        enter =
            if (still) {
                EnterTransition.None
            } else {
                fadeIn(Motion.settle()) + slideInVertically(Motion.settle()) { it / ENTER_SLIDE_DIVISOR }
            },
        exit =
            if (still) {
                ExitTransition.None
            } else {
                fadeOut(Motion.ease(EXIT_DURATION_MS)) + slideOutVertically(Motion.ease(EXIT_DURATION_MS)) { it / ENTER_SLIDE_DIVISOR }
            },
        modifier = modifier.fillMaxSize().releaseFocusOnExit(visible),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(0, backOffset.value.roundToInt()) }
                .background(colors.canvas)
                .then(if (applyStatusBarsPadding) Modifier.statusBarsPadding() else Modifier)
                .then(if (applyImePadding) Modifier.imePadding() else Modifier)
                .pointerInput(Unit) { detectTapGestures { } },
            content = content,
        )
    }
}
