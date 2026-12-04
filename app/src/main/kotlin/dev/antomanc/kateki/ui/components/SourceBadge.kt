package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Uppercase mono badge in a 1 dp ring: cooking state (RAW / COOKED) or data source (CREA, USDA, Est). */
@Composable
fun SourceBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        style = KatekiTheme.type.badge,
        color = KatekiTheme.colors.inkSecondary,
        maxLines = 1,
        modifier =
            modifier
                .border(1.dp, KatekiTheme.colors.rule, RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}
