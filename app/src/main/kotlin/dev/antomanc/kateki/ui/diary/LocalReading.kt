package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.WeighedFood
import dev.antomanc.kateki.core.model.WeighedFoods
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs

/** Mirror the all-or-nothing saved-food path, including the validator, before Send. */
internal fun List<MealItem>.checkedReading(): RoundedNutrients? {
    val result = AtwaterValidator.validate(this)
    return if (result.rejected.isEmpty()) NutritionCalculator.mealTotals(result.items) else null
}

internal sealed interface LocalDraft {
    data class Exact(val totals: RoundedNutrients) : LocalDraft

    data class Choices(val options: ImmutableList<WeighedFoods.Completion>) : LocalDraft
}

@Composable
internal fun rememberReading(state: DayUiState): LocalDraft? {
    val pantry = remember(state.presets, state.products) { lazy { WeighedFoods(state.presets, state.products) } }
    return remember(pantry, state.draft, state.draftPhoto) {
        if (state.draftPhoto != null) return@remember null
        val portions = WeighedFood.parse(state.draft) ?: return@remember null
        if (state.presets.any { it.name.equals(state.draft.trim(), ignoreCase = true) }) return@remember null
        val exact = pantry.value.resolve(portions)
        if (exact != null) return@remember exact.checkedReading()?.let(LocalDraft::Exact)
        val options = pantry.value.completions(state.draft, portions)
        if (options.isEmpty()) null else LocalDraft.Choices(options.toImmutableList())
    }
}

@Composable
internal fun LocalChoices(
    choices: LocalDraft.Choices,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.options.forEachIndexed { index, choice ->
            InkButton(choice.label, { onChoose(choice.text) }, Modifier.testTag("scale_choice_$index"), InkButtonKind.SECONDARY)
        }
    }
}

@Composable
internal fun LocalReading(
    totals: RoundedNutrients,
    modifier: Modifier = Modifier,
    remaining: Int? = null,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val letters = macroLetters()
    val formats = rememberFormats()
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag("local_reading"),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            OdometerNumber(totals.kcal, type.labelMedium, colors.ink)
            Text(stringResource(R.string.kcal_unit), style = type.small, color = colors.inkSecondary)
            Text(buildAnnotatedString { appendMacros(totals, letters, leadingSeparator = false) }, style = type.label, color = colors.ink)
        }
        val suffix =
            remaining
                ?.let {
                    val label = stringResource(if (it < 0) R.string.kcal_over else R.string.kcal_left)
                    " · ${formats.integer(abs(it))} $label"
                }.orEmpty()
        Text(stringResource(R.string.local_no_ai) + suffix, style = type.small, color = colors.inkSecondary)
    }
}
