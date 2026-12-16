package dev.antomanc.kateki.ui.plan

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.PhaseGlyph
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.turnPage
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.settings.ProfileUnits
import dev.antomanc.kateki.ui.shared.ChoiceRow
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

private val OnboardingGutter = 22.dp

/** The first-launch steps; the result is the last page, not a step. */
enum class OnboardingStep { PROFILE, GOAL, DIET, RESULT }

private const val STEP_COUNT = 3

/**
 * Where the setup is, and the weight on its ruler. [weightDirty] is a weight moved but not saved
 * yet: Next on the body step saves it once, and coming Back does not save it again.
 */
@Immutable
data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.PROFILE,
    val weightKg: Double,
    val weightDirty: Boolean = false,
) {
    fun withWeight(kg: Double) = copy(weightKg = kg, weightDirty = true)

    /** The next step, and the weight Next must save on the way (null: nothing to save). */
    fun next(): Pair<OnboardingState, Double?> {
        val save = weightKg.takeIf { step == OnboardingStep.PROFILE && weightDirty }
        return copy(step = step.following(), weightDirty = weightDirty && save == null) to save
    }

    /** Skipping a step saves nothing it holds. */
    fun skip() = copy(step = step.following())

    fun back() = copy(step = OnboardingStep.entries[(step.ordinal - 1).coerceAtLeast(0)])

    companion object {
        private fun OnboardingStep.following() = OnboardingStep.entries[(ordinal + 1).coerceAtMost(OnboardingStep.RESULT.ordinal)]

        val Saver: Saver<OnboardingState, Any> =
            listSaver(
                save = { listOf(it.step.ordinal, it.weightKg, it.weightDirty) },
                restore = { OnboardingState(OnboardingStep.entries[it[0] as Int], it[1] as Double, it[2] as Boolean) },
            )
    }
}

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
    onUnitsChange: (MeasurementUnits) -> Unit = {},
) {
    var setup by rememberSaveable(stateSaver = OnboardingState.Saver) {
        mutableStateOf(OnboardingState(initialStep, state.weightKg ?: MacroPlanner.FALLBACK_WEIGHT_KG))
    }
    val step = setup.step
    val weightKg = setup.weightKg
    val focus = LocalFocusManager.current
    val next = {
        focus.clearFocus()
        val (after, save) = setup.next()
        save?.let(actions::onWeightChange)
        setup = after
    }
    Column(
        modifier
            .turnPage(step.ordinal)
            .verticalScroll(key(step) { rememberScrollState() })
            .navigationBarsPadding()
            .padding(horizontal = OnboardingGutter)
            .padding(top = 6.dp, bottom = 20.dp)
            .testTag("onboarding_${step.name.lowercase()}"),
    ) {
        if (step != OnboardingStep.RESULT) StepHeader(step.ordinal + 1, onSkip = { setup = setup.skip() })
        when (step) {
            OnboardingStep.PROFILE -> {
                StepTitle(stringResource(R.string.onboarding_profile_title))
                Hint(stringResource(R.string.onboarding_profile_body), Modifier.padding(top = 6.dp))
                ProfileUnits(onUnitsChange)
                FieldLabel(stringResource(R.string.plan_weight))
                BodyWeightValue(weightKg, { setup = setup.withWeight(it) })
                WeightRuler(
                    weightKg = weightKg,
                    onWeightChange = { setup = setup.withWeight(it) },
                    accessibilityLabel = weightString(R.string.onboarding_weight_cd),
                    modifier = Modifier.padding(top = 6.dp),
                )
                ProfileFields(state.settings.profile, state.today, actions::onProfileChange)
            }

            OnboardingStep.GOAL -> {
                StepTitle(stringResource(R.string.onboarding_goal_title))
                Spacer(Modifier.height(10.dp))
                OnboardingPhaseChoices(
                    selected = state.onboardingPhase?.strategy,
                    onPick = { strategy ->
                        val draft = PhaseSetupDraft.defaults(strategy, weightKg, state.settings.profile)
                        actions.onOnboardingPhaseChange(draft)
                    },
                )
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
            if (step != OnboardingStep.PROFILE) {
                Spacer(Modifier.height(10.dp))
                WideButton(stringResource(R.string.onboarding_back), primary = false, tag = "onboarding_back") { setup = setup.back() }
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
    val progress by animateFloatAsState(
        number.toFloat() / STEP_COUNT,
        if (LocalReducedMotion.current) snap() else Motion.ease(360),
        label = "setup ink",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val y = size.height - 8.dp.toPx()
                val rtl = layoutDirection == LayoutDirection.Rtl
                val start = Offset(if (rtl) size.width else 0f, y)
                val end = Offset(if (rtl) 0f else size.width, y)
                drawLine(colors.track, start, end, 2.dp.toPx())
                drawLine(colors.accent, start, start + (end - start) * progress, 2.dp.toPx())
            }.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
private fun OnboardingPhaseChoices(
    selected: PhaseStrategy?,
    onPick: (PhaseStrategy) -> Unit,
) {
    val choices =
        listOf(
            PhaseStrategy.INVERSE_CUT,
            PhaseStrategy.LINEAR_CUT,
            PhaseStrategy.DYNAMIC_MAINTENANCE,
            PhaseStrategy.LEAN_BULK,
        )
    Column(Modifier.selectableGroup()) {
        choices.forEachIndexed { index, strategy ->
            if (index > 0) Hairline()
            RadioRow(
                title = phaseName(strategy),
                body = phaseDescription(strategy),
                selected = selected == strategy,
                tag = "onboarding_phase_${strategy.name.lowercase()}",
                onSelect = { onPick(strategy) },
                leading = { PhaseGlyph(strategy) },
            )
        }
    }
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
) = InkButton(
    label = label,
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().testTag(tag),
    kind = if (primary) InkButtonKind.PRIMARY else InkButtonKind.SECONDARY,
)
