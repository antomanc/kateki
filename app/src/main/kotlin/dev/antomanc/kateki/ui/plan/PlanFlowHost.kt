package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkSheet

/** Hosts whichever guided phase flow is currently open (`PhaseSetup`, `CheckIn`, `Break`, `Milestone`, `GuardrailWhy`). */
@Composable
fun PlanFlowHost(
    state: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val flow = state.flow
    InkSheet(
        visible = flow != PlanFlowOverlay.None,
        onDismiss = actions.phases::onCloseFlow,
        dismissLabel = stringResource(R.string.sheet_close),
        topInset = 56.dp,
        modifier = modifier,
    ) {
        when (flow) {
            PlanFlowOverlay.None -> Unit
            is PlanFlowOverlay.Setup -> PhaseSetupSheet(flow, state, actions)
            is PlanFlowOverlay.CheckIn -> CheckInRitualSheet(flow, state, actions.phases)
            is PlanFlowOverlay.Break -> DietBreakSheet(flow.draft, actions.phases)
            is PlanFlowOverlay.Milestone -> MilestoneSheet(flow, actions.phases)
            is PlanFlowOverlay.GuardrailWhy -> GuardrailWhySheet(flow.guardrail, actions.phases)
        }
    }
}
