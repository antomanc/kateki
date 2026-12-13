package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/**
 * One live subtree, one set of stationary hit targets. Unlike a crossfade, the previous
 * action is gone the moment state changes. Start the new mark in its first pose, not one
 * frame later. A quick reversal cancels the previous job; initial/restored content is still.
 */
@Composable
internal fun Modifier.inkArrival(
    state: Any?,
    duration: Int = 180,
    paint: ContentDrawScope.(remaining: Float) -> Unit,
): Modifier {
    val reduced = LocalReducedMotion.current
    val previous = remember { mutableStateOf(state) }
    val settle = remember(state, reduced) { Animatable(if (!reduced && previous.value != state) 1f else 0f) }
    SideEffect { previous.value = state }
    LaunchedEffect(settle) {
        if (settle.value > 0f) settle.animateTo(0f, Motion.ease(duration))
    }
    return if (reduced) {
        this
    } else {
        drawWithContent {
            if (settle.value == 0f) drawContent() else paint(settle.value)
        }
    }
}
