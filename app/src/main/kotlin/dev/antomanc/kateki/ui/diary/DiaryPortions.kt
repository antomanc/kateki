package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Right-aligned kcal over total grams; read-only telemetry so the whole row stays modeless. */
@Composable
internal fun DiaryAmounts(
    meal: Meal,
    peer: Boolean,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    Column(
        Modifier
            .widthIn(min = 48.dp)
            .testTag("diary_amounts_${meal.id}"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(if (peer) 2.dp else 4.dp),
    ) {
        if (peer) {
            Text(formats.integer(meal.totalKcalRounded), style = type.labelMedium, color = colors.ink)
        } else {
            OdometerNumber(meal.totalKcalRounded, type.rowKcal, colors.ink)
        }
        if (meal.items.isNotEmpty()) {
            Text("${formats.decimal(meal.items.sumOf { it.grams })} g", style = type.label, color = colors.inkSecondary)
        }
    }
}

/** Pre-logged future days render multi-item ingredients inline as a kitchen prep checklist. */
@Composable
internal fun DiaryPortions(
    meal: Meal,
    prelogged: Boolean,
    onEdit: (Long) -> Unit,
) {
    if (!prelogged || meal.items.size < 2) return
    IngredientWeights(meal, onEdit)
}

@Composable
private fun IngredientWeights(
    meal: Meal,
    onEdit: (Long) -> Unit,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    Column(Modifier.padding(top = 4.dp)) {
        meal.items.forEach { item ->
            val edit = stringResource(R.string.item_grams_ruler, item.name)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .pressScale(onClickLabel = edit) { onEdit(item.id) }
                    .testTag("diary_ingredient_${meal.id}_${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(item.name, style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
                item.weightState.badge()?.let { Text(it, style = type.label, color = colors.inkSecondary) }
                Text("${formats.decimal(item.grams)} g", style = type.labelMedium, color = colors.ink)
            }
        }
    }
}
