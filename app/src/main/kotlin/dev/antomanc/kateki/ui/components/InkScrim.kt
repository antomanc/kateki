package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

internal const val SHEET_EXIT_MS = 260
private const val SCRIM_TOP_ALPHA = 0.15f

/**
 * Veil under a sheet or an open composer: it darkens the page from light at the top to the full
 * scrim at the bottom, takes every touch so nothing underneath can be used, and a tap on it
 * closes what sits above.
 */
@Composable
fun InkScrim(
    visible: Boolean,
    onDismiss: () -> Unit,
    dismissLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        visible,
        enter = if (still) EnterTransition.None else fadeIn(Motion.settle()),
        exit = if (still) ExitTransition.None else fadeOut(Motion.ease(SHEET_EXIT_MS)),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(colors.scrim.copy(alpha = colors.scrim.alpha * SCRIM_TOP_ALPHA), colors.scrim)))
                .clickable(interactionSource = null, indication = null, onClickLabel = dismissLabel, onClick = onDismiss),
        )
    }
}
