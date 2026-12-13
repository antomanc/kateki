package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Short labels and spoken descriptions for the three macros, from string resources. */
data class MacroLabels(
    val protein: String,
    val carbs: String,
    val fat: String,
    val describe: (letter: String, eaten: Int, target: Int) -> String,
)

/**
 * P / C / F in three equal columns spanning exactly the ink bar's width, each with a 2 dp
 * underline in its earth tone filled to eaten/target.
 */
@Composable
fun MacroRow(
    consumed: RoundedNutrients,
    targets: Targets,
    labels: MacroLabels,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        // Choose one rhythm for all three tracks *before* the first three-digit value arrives.
        val twoLines =
            maxWidth < with(LocalDensity.current) {
                KatekiTheme.type.macro.fontSize
                    .toDp() * 15
            } + 48.dp
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (twoLines) 10.dp else 18.dp)) {
            Macro(labels.protein, consumed.protein, targets.protein, colors.protein, labels, twoLines, Modifier.weight(1f))
            Macro(labels.carbs, consumed.carbs, targets.carbs, colors.carbs, labels, twoLines, Modifier.weight(1f))
            Macro(labels.fat, consumed.fat, targets.fat, colors.fat, labels, twoLines, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Macro(
    letter: String,
    eaten: Int,
    target: Int,
    tone: Color,
    labels: MacroLabels,
    twoLines: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val fraction by animateFloatAsState(
        if (target > 0) (eaten.toFloat() / target).coerceIn(0f, 1f) else 0f,
        if (LocalReducedMotion.current) snap() else Motion.ease(280),
        label = "macro",
    )
    Column(modifier.clearAndSetSemantics { contentDescription = labels.describe(letter, eaten, target) }) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(letter, style = type.labelMedium, color = tone)
            Spacer(Modifier.width(4.dp))
            OdometerNumber(eaten, type.macro, colors.ink)
            if (!twoLines) Text("/$target", style = type.macro, color = colors.inkSecondary)
        }
        if (twoLines) Text("/$target", style = type.macro, color = colors.inkSecondary)
        Box(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(colors.track)
                .drawBehind {
                    val width = size.width * fraction
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(tone, Offset(start, 0f), Size(width, size.height))
                },
        )
    }
}
