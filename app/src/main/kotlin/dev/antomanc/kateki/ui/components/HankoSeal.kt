package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** 完, "complete": the seal pressed when a phase ends. */
const val HANKO_COMPLETE = "完"

private val SealSize = 44.dp
private val SealShape = RoundedCornerShape(4.dp)
private val SealBorder = 1.5.dp
private const val WASH_ALPHA = 0.08f
private const val STAMP_SCALE = 1.15f

/**
 * The one-time vermilion stamp of a completed phase: a 44 dp seal with a faint accent wash and
 * [symbol] at its centre. It presses in once, from 1.15× and transparent to rest on the no-bounce
 * spring, with one confirm haptic; under [LocalReducedMotion] it is simply there. A recomposition
 * or a rotation does not stamp it again.
 */
@Composable
fun HankoSeal(
    modifier: Modifier = Modifier,
    symbol: String = HANKO_COMPLETE,
    contentDescription: String? = null,
) {
    val colors = KatekiTheme.colors
    val reduced = LocalReducedMotion.current
    val haptics = LocalInkHaptics.current
    var stamped by rememberSaveable { mutableStateOf(reduced) }
    val progress = remember { Animatable(if (stamped) 1f else 0f) }
    LaunchedEffect(progress) {
        if (!stamped) {
            stamped = true
            haptics.confirm()
            progress.animateTo(1f, Motion.settle())
        }
    }
    Box(
        modifier
            .size(SealSize)
            .graphicsLayer {
                val p = progress.value
                val scale = STAMP_SCALE - (STAMP_SCALE - 1f) * p
                scaleX = scale
                scaleY = scale
                alpha = p
            }.background(colors.accent.copy(alpha = WASH_ALPHA), SealShape)
            .border(SealBorder, colors.accent, SealShape)
            .clearAndSetSemantics { contentDescription?.let { this.contentDescription = it } },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = KatekiTheme.type.title.copy(fontSize = 24.sp, lineHeight = 26.sp), color = colors.accent)
    }
}
