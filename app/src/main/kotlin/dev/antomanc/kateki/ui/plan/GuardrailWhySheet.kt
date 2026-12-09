package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Explains why a guardrail fired, citing the user's own numbers and the primary scientific source. */
@Composable
internal fun GuardrailWhySheet(
    guardrail: Guardrail,
    flows: PhaseFlowActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val actionLabel = guardrailActionLabel(guardrail.primaryAction)
    FlowPage("guardrail_why_sheet", modifier) {
        Text(
            guardrailTitle(guardrail),
            style = type.titleItalic,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            guardrailBody(guardrail),
            style = type.body,
            color = colors.ink,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            guardrailWhy(guardrail.kind),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            stringResource(R.string.guardrail_source, guardrail.sourceCitation),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 14.dp),
        )
        Spacer(Modifier.height(22.dp))
        if (actionLabel != null) {
            WideInkButton(actionLabel, "guardrail_why_action", { flows.onGuardrailAction(guardrail) })
            if (guardrail.level != GuardrailLevel.LIMIT) {
                Spacer(Modifier.height(10.dp))
                WideInkButton(
                    stringResource(R.string.guardrail_dismiss),
                    "guardrail_why_dismiss",
                    { flows.onDismissGuardrail(guardrail) },
                    primary = false,
                )
            }
        } else if (guardrail.level != GuardrailLevel.LIMIT) {
            WideInkButton(stringResource(R.string.guardrail_dismiss), "guardrail_why_dismiss", { flows.onDismissGuardrail(guardrail) })
        }
    }
}
