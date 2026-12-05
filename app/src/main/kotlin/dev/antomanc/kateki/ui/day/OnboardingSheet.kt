package dev.antomanc.kateki.ui.day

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val OnboardingGutter = 22.dp

/**
 * Serene, single-screen first-launch setup: diet profile, daily kcal target, and a direct path
 * to choosing an AI provider or starting immediately. Skippable in one gesture.
 */
@Composable
fun OnboardingSheetContent(
    settings: UserSettings,
    settingsActions: SettingsActions,
    onboardingActions: OnboardingActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = OnboardingGutter)
            .padding(top = 6.dp, bottom = 20.dp),
    ) {
        Text(stringResource(R.string.onboarding_title), style = type.titleItalic, color = colors.ink)
        Text(
            stringResource(R.string.onboarding_body),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 8.dp),
        )

        SectionTitle(stringResource(R.string.settings_diet))
        Column(Modifier.selectableGroup()) {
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
                ChoiceRow(label, selected = settings.diet.profile == profile, showDivider = index > 0) {
                    settingsActions.onDietProfileChange(profile)
                }
            }
        }

        SectionTitle(stringResource(R.string.settings_targets))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.target_kcal), style = type.label, color = colors.inkSecondary)
            NumberField(
                value = settings.targets.kcal,
                onValue = { kcal -> settingsActions.onTargetsChange(settings.targets.copy(kcal = kcal)) },
                modifier = Modifier.weight(1f).testTag("onboarding_kcal_input"),
            )
        }

        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .background(colors.ink)
                .pressScale { onboardingActions.onCompleteOnboarding(openSettings = true) }
                .testTag("onboarding_setup_ai"),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.onboarding_setup_ai), style = type.smallMedium, color = colors.canvas)
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(CircleShape)
                .border(1.dp, colors.rule, CircleShape)
                .pressScale { onboardingActions.onCompleteOnboarding(openSettings = false) }
                .testTag("onboarding_start"),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.onboarding_start), style = type.body, color = colors.ink)
        }
    }
}
