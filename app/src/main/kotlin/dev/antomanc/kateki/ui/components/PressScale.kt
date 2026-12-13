package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.LocalKatekiColors
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.launch

private const val PRESSED_SCALE = 0.97f

/**
 * The one way to make something tappable: no ripple, a critically damped scale-down to 0.97
 * while pressed, and a light haptic tick on press (SPEC §2.3).
 */
fun Modifier.pressScale(
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier =
    clickable(
        interactionSource = null,
        indication = PressScaleIndication,
        enabled = enabled,
        role = role,
        onClickLabel = onClickLabel,
        onClick = onClick,
    )

/** Indication that scales the content instead of drawing a ripple. */
data object PressScaleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressScaleNode(interactionSource)
}

private class PressScaleNode(
    private val interactionSource: InteractionSource,
) : Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)
    private var focused = false

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus, is FocusInteraction.Unfocus -> {
                        focused = interaction is FocusInteraction.Focus
                        invalidateDraw()
                    }

                    is PressInteraction.Press -> {
                        currentValueOf(LocalInkHaptics).press()
                        animateTo(PRESSED_SCALE)
                    }

                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        animateTo(1f)
                    }
                }
            }
        }
    }

    private fun animateTo(target: Float) {
        coroutineScope.launch {
            if (currentValueOf(LocalReducedMotion)) {
                scale.snapTo(1f)
                invalidateDraw()
            } else {
                scale.animateTo(target, Motion.settle()) { invalidateDraw() }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        scale(scale.value) { this@draw.drawContent() }
        val stroke = 2.dp.toPx()
        if (focused && size.minDimension > stroke) {
            drawRoundRect(
                currentValueOf(LocalKatekiColors).accent,
                Offset(stroke / 2, stroke / 2),
                Size(size.width - stroke, size.height - stroke),
                CornerRadius(8.dp.toPx()),
                style = Stroke(stroke),
            )
        }
    }
}
