package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun ScaleResults(
    choices: ImmutableList<MealItem>,
    onLog: (MealItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    val shape = RoundedCornerShape(12.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.local_results), style = type.small, color = colors.inkSecondary)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEachIndexed { index, item ->
                val state =
                    when (item.weightState) {
                        WeightState.RAW -> stringResource(R.string.state_raw) + " · "
                        WeightState.COOKED -> stringResource(R.string.state_cooked) + " · "
                        WeightState.AS_SERVED -> ""
                    }
                val kcal = formats.integer(item.nutrients.rounded().kcal)
                Column(
                    Modifier
                        .widthIn(max = 224.dp)
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .background(colors.sheet)
                        .border(1.dp, colors.rule, shape)
                        .pressScale(onClickLabel = stringResource(R.string.usual_add, item.name)) { onLog(item) }
                        .testTag("local_result_$index")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(item.name, style = type.rowTitle, color = colors.ink)
                    Text(
                        "$state${formats.decimal(item.grams)} g · $kcal kcal",
                        style = type.label,
                        color = colors.inkSecondary,
                    )
                }
            }
        }
    }
}
