package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.components.InkFullScreen
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme

/**
 * Hosts whichever guided phase flow is currently open: multi-step flows (`Setup`, `CheckIn`,
 * `Break`, `Milestone`) own the full viewport via [InkFullScreen] with zero sheet drag conflicts;
 * short guardrail explanations stay in a lightweight [InkSheet].
 */
@Composable
fun PlanFlowHost(
    state: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val flow = state.flow
    val fullScreenFlow = flow.takeIf { it != PlanFlowOverlay.None && it !is PlanFlowOverlay.GuardrailWhy }
    val lastFullScreen = remember { mutableStateOf<PlanFlowOverlay?>(null) }
    if (fullScreenFlow != null) lastFullScreen.value = fullScreenFlow
    val shownFullScreen = fullScreenFlow ?: lastFullScreen.value

    val guardrail = flow as? PlanFlowOverlay.GuardrailWhy
    val lastGuardrail = remember { mutableStateOf<PlanFlowOverlay.GuardrailWhy?>(null) }
    if (guardrail != null) lastGuardrail.value = guardrail
    val shownGuardrail = guardrail ?: lastGuardrail.value

    Box(modifier.fillMaxSize()) {
        InkFullScreen(
            visible = fullScreenFlow != null,
            onDismiss = actions.phases::onCloseFlow,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp, end = 10.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = stringResource(R.string.sheet_close), onClick = actions.phases::onCloseFlow),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            InkIcons.Close,
                            contentDescription = null,
                            tint = KatekiTheme.colors.inkSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (val active = shownFullScreen) {
                        is PlanFlowOverlay.Setup -> PhaseSetupSheet(active, state, actions)
                        is PlanFlowOverlay.CheckIn -> CheckInRitualSheet(active, state, actions.phases)
                        is PlanFlowOverlay.Break -> DietBreakSheet(active.draft, actions.phases)
                        is PlanFlowOverlay.Milestone -> MilestoneSheet(active, actions.phases)
                        null, PlanFlowOverlay.None, is PlanFlowOverlay.GuardrailWhy -> Unit
                    }
                }
            }
        }
        InkSheet(
            visible = guardrail != null,
            onDismiss = actions.phases::onCloseFlow,
            dismissLabel = stringResource(R.string.sheet_close),
            topInset = 72.dp,
        ) {
            shownGuardrail?.let { GuardrailWhySheet(it.guardrail, actions.phases) }
        }
    }
}
