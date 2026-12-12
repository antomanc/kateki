package dev.antomanc.kateki.ui.diary

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import java.time.LocalDate

/** Pool matching portions across meals. A dry weight and a cooked weight stay separate. */
internal fun prepList(
    items: List<MealItem>,
    formats: Formats,
    raw: String,
    cooked: String,
): String =
    items
        .groupBy { Triple(it.foodKey, it.name.trim().lowercase(), it.weightState) }
        .values
        .joinToString("\n") { portions ->
            val item = portions.first()
            val qualifier =
                when (item.weightState) {
                    WeightState.RAW -> " ($raw)"
                    WeightState.COOKED -> " ($cooked)"
                    WeightState.AS_SERVED -> ""
                }
            "${formats.decimal(portions.sumOf { it.grams })} g · ${item.name}$qualifier"
        }

@Composable
internal fun CopyPrepList(
    date: LocalDate,
    sittings: ImmutableList<MealSitting>,
    modifier: Modifier = Modifier,
) {
    // Don't hand off a partial list while even one estimate is still missing.
    if (sittings.isEmpty() || sittings.any { sitting -> sitting.meals.any { it.items.isEmpty() } }) return
    val context = LocalContext.current
    val formats = rememberFormats()
    val label = stringResource(R.string.diary_copy_portions)
    val raw = stringResource(R.string.state_raw)
    val cooked = stringResource(R.string.state_cooked)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(onClickLabel = label) {
                val list = prepList(sittings.flatMap { it.allItems }, formats, raw, cooked)
                val clip = ClipData.newPlainText(label, "${formats.dayMonth(date)}\n$list")
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            }.testTag("copy_prep_list"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(InkIcons.Copy, contentDescription = null, tint = KatekiTheme.colors.inkSecondary, modifier = Modifier.size(16.dp))
        Text(label, style = KatekiTheme.type.small, color = KatekiTheme.colors.ink)
    }
}
