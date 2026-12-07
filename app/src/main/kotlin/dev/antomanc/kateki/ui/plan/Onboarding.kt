package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.shared.ChoiceRow
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val OnboardingGutter = 22.dp

/** The first-launch steps; the result is the last page, not a step. */
enum class OnboardingStep { PROFILE, GOAL, DIET, RESULT }

private const val STEP_COUNT = 3

/**
 * First-launch setup in three skippable steps (body, goal, diet), then the plan they make. Without
 * a body there is no estimate, so the plan starts manual at the default.
 */
@Composable
fun OnboardingContent(
    state: PlanUiState,
    actions: PlanActions,
    diet: DietaryProfile,
    onDietChange: (DietaryProfile) -> Unit,
    onFinish: (openSettings: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    initialStep: OnboardingStep = OnboardingStep.PROFILE,
) {
    var stepIndex by rememberSaveable { mutableIntStateOf(initialStep.ordinal) }
    var weightKg by rememberSaveable { mutableDoubleStateOf(state.weightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG) }
    var weightTouched by rememberSaveable { mutableStateOf(false) }
    val step = OnboardingStep.entries[stepIndex]
    val next = {
        if (step == OnboardingStep.PROFILE && weightTouched) actions.onWeightChange(weightKg)
        stepIndex = (stepIndex + 1).coerceAtMost(OnboardingStep.RESULT.ordinal)
    }
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = OnboardingGutter)
            .padding(top = 6.dp, bottom = 20.dp)
            .testTag("onboarding_${step.name.lowercase()}"),
    ) {
        if (step != OnboardingStep.RESULT) StepHeader(step.ordinal + 1, onSkip = { stepIndex += 1 })
        when (step) {
            OnboardingStep.PROFILE -> {
                StepTitle(stringResource(R.string.onboarding_profile_title))
                Hint(stringResource(R.string.onboarding_profile_body), Modifier.padding(top = 6.dp))
                FieldLabel(stringResource(R.string.plan_weight))
                Text(kg1(weightKg, rememberFormats()) + " kg", style = KatekiTheme.type.macro, color = KatekiTheme.colors.accent)
                WeightRuler(
                    weightKg = weightKg,
                    onWeightChange = {
                        weightKg = it
                        weightTouched = true
                    },
                    accessibilityLabel = stringResource(R.string.onboarding_weight_cd),
                    modifier = Modifier.padding(top = 6.dp),
                )
                ProfileFields(state.settings.profile, state.today, actions::onProfileChange)
            }

            OnboardingStep.GOAL -> {
                StepTitle(stringResource(R.string.onboarding_goal_title))
                Spacer(Modifier.height(12.dp))
                GoalFields(state.settings.goal, state.weightKg, actions::onGoalChange)
                PlanWarnings(state)
            }

            OnboardingStep.DIET -> {
                StepTitle(stringResource(R.string.onboarding_diet_title))
                Hint(stringResource(R.string.onboarding_body), Modifier.padding(top = 6.dp, bottom = 8.dp))
                DietChoices(diet, onDietChange)
            }

            OnboardingStep.RESULT -> {
                StepTitle(stringResource(R.string.onboarding_result_title))
                val guided = state.guidedTargets
                if (guided != null) {
                    PlanHeadline(state, Modifier.padding(top = 12.dp), targets = guided)
                } else {
                    Hint(
                        stringResource(R.string.onboarding_result_manual, rememberFormats().integer(Targets.DEFAULT.kcal)),
                        Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        if (step == OnboardingStep.RESULT) {
            WideButton(stringResource(R.string.onboarding_setup_ai), primary = true, tag = "onboarding_setup_ai") { onFinish(true) }
            Spacer(Modifier.height(10.dp))
            WideButton(stringResource(R.string.onboarding_start), primary = false, tag = "onboarding_start") { onFinish(false) }
        } else {
            WideButton(stringResource(R.string.onboarding_next), primary = true, tag = "onboarding_next", onClick = next)
            if (stepIndex > 0) {
                Spacer(Modifier.height(10.dp))
                WideButton(stringResource(R.string.onboarding_back), primary = false, tag = "onboarding_back") { stepIndex -= 1 }
            }
        }
    }
}

@Composable
private fun StepHeader(
    number: Int,
    onSkip: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val skip = stringResource(R.string.onboarding_skip)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.onboarding_step, number, STEP_COUNT),
            style = KatekiTheme.type.label,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .height(48.dp)
                .pressScale(onClickLabel = skip, onClick = onSkip)
                .padding(horizontal = 8.dp)
                .testTag("onboarding_skip"),
            contentAlignment = Alignment.Center,
        ) {
            Text(skip, style = KatekiTheme.type.small, color = colors.inkSecondary)
        }
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(text, style = KatekiTheme.type.titleItalic, color = KatekiTheme.colors.ink, modifier = Modifier.semantics { heading() })
}

@Composable
private fun DietChoices(
    diet: DietaryProfile,
    onChange: (DietaryProfile) -> Unit,
) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.Top) {
        DietaryProfile.entries.forEachIndexed { index, profile ->
            val label =
                stringResource(
                    when (profile) {
                        DietaryProfile.OMNIVORE -> R.string.diet_omnivore
                        DietaryProfile.VEGETARIAN -> R.string.diet_vegetarian
                        DietaryProfile.VEGAN -> R.string.diet_vegan
                        DietaryProfile.PESCATARIAN -> R.string.diet_pescatarian
                    },
                )
            ChoiceRow(label, selected = diet == profile, showDivider = index > 0) { onChange(profile) }
        }
    }
}

@Composable
private fun WideButton(
    label: String,
    primary: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .then(if (primary) Modifier.background(colors.ink) else Modifier.border(1.dp, colors.rule, CircleShape))
            .pressScale(onClickLabel = label, onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = if (primary) KatekiTheme.type.smallMedium else KatekiTheme.type.body,
            color = if (primary) colors.canvas else colors.ink,
        )
    }
}
