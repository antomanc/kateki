package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.SourceBadge
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.roundToInt

private val SearchGutter = 22.dp

/** Offline ingredient picker over learned portions (`user_food_memory`) and `nutrition_core.db`. */
@Composable
fun FoodSearchSheetContent(
    query: String,
    results: ImmutableList<FoodSearchCandidate>,
    actions: FoodSearchActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val closeLabel = stringResource(R.string.sheet_close)
    Column(modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = SearchGutter, end = 12.dp, top = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.food_search_title),
                style = type.title,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = closeLabel, onClick = actions::onCloseFoodSearch)
                    .semantics { contentDescription = closeLabel }
                    .testTag("food_search_close"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
            }
        }
        PillField(
            value = query,
            onValueChange = actions::onFoodSearchQueryChange,
            placeholder = stringResource(R.string.food_search_placeholder),
            modifier = Modifier.padding(horizontal = SearchGutter).testTag("food_search_input"),
        )
        if (query.isBlank() && results.isNotEmpty()) {
            Text(
                stringResource(R.string.food_search_recent),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(start = SearchGutter, end = SearchGutter, top = 14.dp, bottom = 4.dp),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }
        if (results.isEmpty()) {
            Text(
                stringResource(R.string.food_search_empty),
                style = type.body,
                color = colors.inkSecondary,
                modifier = Modifier.padding(horizontal = SearchGutter, vertical = 18.dp),
            )
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                itemsIndexed(results, key = { _, item -> "${item.foodKey}_${item.fromMemory}" }) { index, candidate ->
                    FoodCandidateRow(
                        candidate = candidate,
                        showDivider = index > 0,
                        onSelect = { actions.onAddIngredient(candidate) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FoodCandidateRow(
    candidate: FoodSearchCandidate,
    showDivider: Boolean,
    onSelect: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        if (showDivider) {
            Box(
                Modifier
                    .padding(horizontal = SearchGutter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .pressScale(onClick = onSelect)
                .padding(horizontal = SearchGutter, vertical = 10.dp)
                .testTag("food_candidate_${candidate.foodKey}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(candidate.name, style = type.body, color = colors.ink)
                val badges = listOfNotNull(candidate.weightState.badge(), candidate.source.badge())
                Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    badges.forEach { SourceBadge(it) }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    stringResource(R.string.food_search_per_100g, candidate.per100g.kcal.roundToInt()),
                    style = type.label,
                    color = colors.inkSecondary,
                )
                Text(
                    "${candidate.defaultGrams} g",
                    style = type.small,
                    color = colors.ink,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
