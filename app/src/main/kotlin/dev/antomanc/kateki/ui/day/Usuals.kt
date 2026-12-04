package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList

@Composable
private fun macroLetters(): List<Pair<String, Color>> {
    val colors = KatekiTheme.colors
    return listOf(
        stringResource(R.string.macro_protein_letter) to colors.protein,
        stringResource(R.string.macro_carbs_letter) to colors.carbs,
        stringResource(R.string.macro_fat_letter) to colors.fat,
    )
}

/** "Abituali": the quiet quick-add list of the unfolded left pane. */
@Composable
fun UsualsSection(
    presets: ImmutableList<Preset>,
    onQuickAdd: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val letters = macroLetters()
    Column(modifier.fillMaxWidth().padding(top = 22.dp)) {
        Text(
            stringResource(R.string.usual_title),
            style = type.sectionItalic,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(6.dp))
        presets.forEachIndexed { index, preset ->
            val description = stringResource(R.string.usual_add, preset.name)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .drawBehind {
                        if (index > 0) {
                            drawLine(colors.hairline, Offset(10.dp.toPx(), 0f), Offset(size.width - 10.dp.toPx(), 0f), 1.dp.toPx())
                        }
                    }.clip(RoundedCornerShape(12.dp))
                    .pressScale(onClickLabel = description) { onQuickAdd(preset.id) }
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, style = type.presetTitle, color = colors.ink)
                    val macros = buildAnnotatedString { appendMacros(preset.totals, letters, leadingSeparator = false) }
                    if (macros.isNotEmpty()) {
                        Text(macros, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                Text(formats.integer(preset.totals.kcal), style = type.itemKcal, color = colors.ink)
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier.size(32.dp).border(1.dp, colors.rule, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.Plus, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Usual meals as chips above the dock while typing on the cover screen. */
@Composable
fun UsualChips(
    presets: ImmutableList<Preset>,
    onQuickAdd: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.forEach { preset ->
            val description = stringResource(R.string.usual_add, preset.name)
            Row(
                Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(colors.sheet)
                    .border(1.dp, colors.rule, CircleShape)
                    .clearAndSetSemantics {
                        contentDescription = description
                        onClick(description) {
                            onQuickAdd(preset.id)
                            true
                        }
                    }.pressScale { onQuickAdd(preset.id) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(preset.name, style = type.small, color = colors.ink, maxLines = 1)
                Spacer(Modifier.width(6.dp))
                Text(formats.integer(preset.totals.kcal), style = type.label, color = colors.inkSecondary)
            }
        }
    }
}
