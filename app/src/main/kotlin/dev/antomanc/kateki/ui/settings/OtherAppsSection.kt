package dev.antomanc.kateki.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** An app by the same author. The name is a brand and stays untranslated. */
internal class OtherApp(
    val name: String,
    @StringRes val description: Int,
    val url: String,
)

internal val otherApps =
    listOf(
        OtherApp("Ameki", R.string.other_app_ameki, "https://github.com/antomanc/ameki"),
        OtherApp("Tameki", R.string.other_app_tameki, "https://github.com/antomanc/tameki"),
    )

/** The author's other apps, one hairline-separated row each; a tap opens the app's GitHub page. */
@Composable
internal fun OtherAppsSection() {
    val uriHandler = LocalUriHandler.current
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        SectionTitle(stringResource(R.string.settings_other_apps))
        otherApps.forEachIndexed { index, app ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .pressScale { uriHandler.openUri(app.url) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(app.name, style = type.rowTitle, color = colors.ink)
                    Text(stringResource(app.description), style = type.small, color = colors.inkSecondary)
                }
                Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}
