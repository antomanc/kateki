package dev.antomanc.kateki.ui.day

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.data.health.HealthConnectSink
import dev.antomanc.kateki.core.data.health.HealthConnectWeights
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.rememberSyncedTextFieldState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableSet

private val Gutter = 22.dp
private val MaxContentWidth = 640.dp

/** Settings sections that own their state: the AI provider first, backup last. */
@Immutable
class SettingsSlots(
    val ai: @Composable () -> Unit,
    val backup: @Composable () -> Unit,
)

/** The settings tab, one scrolling column (centred and capped in width on the inner display). */
@Composable
fun SettingsScreen(
    settings: UserSettings,
    actions: SettingsActions,
    slots: SettingsSlots,
    modifier: Modifier = Modifier,
    presets: ImmutableList<Preset> = persistentListOf(),
    onRenamePreset: (Long, String) -> Unit = { _, _ -> },
    onDeletePreset: (Long) -> Unit = {},
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Box(modifier.fillMaxSize().background(colors.canvas), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = MaxContentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Gutter)
                .padding(top = 10.dp, bottom = 20.dp),
        ) {
            Text(
                stringResource(R.string.settings_title),
                style = type.titleItalic,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            SettingsSections(settings, actions, slots, presets, onRenamePreset, onDeletePreset)
        }
    }
}

@Composable
private fun SettingsSections(
    settings: UserSettings,
    actions: SettingsActions,
    slots: SettingsSlots,
    presets: ImmutableList<Preset>,
    onRenamePreset: (Long, String) -> Unit,
    onDeletePreset: (Long) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        // First: nothing is estimated until a provider is set, and the error toast lands here.
        slots.ai()

        SectionTitle(stringResource(R.string.settings_theme))
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.theme_system)),
                    Segment(stringResource(R.string.theme_washi)),
                    Segment(stringResource(R.string.theme_sumi)),
                ),
            selectedIndex = settings.theme.ordinal,
            onSelect = { actions.onThemeChange(ThemePreference.entries[it]) },
            showCheck = false,
        )

        SectionTitle(stringResource(R.string.settings_diet))
        Text(stringResource(R.string.settings_diet_body), style = type.small, color = colors.inkSecondary)
        Column(Modifier.padding(top = 6.dp).selectableGroup()) {
            DietaryProfile.entries.forEachIndexed { index, profile ->
                DietOption(profile, selected = settings.diet.profile == profile, showDivider = index > 0) {
                    actions.onDietProfileChange(profile)
                }
            }
        }
        Text(
            stringResource(R.string.settings_diet_notes),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
        PillField(
            value = settings.diet.notes,
            onValueChange = actions::onDietNotesChange,
            placeholder = stringResource(R.string.settings_diet_notes_hint),
        )

        SectionTitle(stringResource(R.string.settings_targets))
        TargetFields(settings.targets, actions::onTargetsChange)
        TrainingTargetsSection(settings.trainingTargets, actions::onTrainingTargetsChange)
        GoalSection(settings.goal, actions::onWeightGoalChange)

        HealthSection(settings, actions)

        if (presets.isNotEmpty()) {
            UsualsManagementSection(presets, onRenamePreset, onDeletePreset)
        }

        slots.backup()
    }
}

@Composable
private fun UsualsManagementSection(
    presets: ImmutableList<Preset>,
    onRenamePreset: (Long, String) -> Unit,
    onDeletePreset: (Long) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val renameLabel = stringResource(R.string.usual_rename)
    val removeLabel = stringResource(R.string.usual_remove)
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editingName by remember { mutableStateOf("") }

    Column {
        SectionTitle(stringResource(R.string.settings_usuals))
        Text(stringResource(R.string.settings_usuals_body), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        presets.forEachIndexed { index, preset ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            if (editingId == preset.id) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillField(
                        value = editingName,
                        onValueChange = { editingName = it },
                        placeholder = preset.name,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colors.ink)
                            .pressScale(onClickLabel = stringResource(R.string.meal_time_done)) {
                                onRenamePreset(preset.id, editingName)
                                editingId = null
                            }.semantics { contentDescription = renameLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Check, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(preset.name, style = type.body, color = colors.ink, modifier = Modifier.weight(1f), maxLines = 1)
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = renameLabel) {
                                editingId = preset.id
                                editingName = preset.name
                            }.semantics { contentDescription = renameLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Edit, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = removeLabel) { onDeletePreset(preset.id) }
                            .semantics { contentDescription = removeLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Trash, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = KatekiTheme.type.sectionItalic,
        color = KatekiTheme.colors.ink,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
    )
}

@Composable
private fun DietOption(
    profile: DietaryProfile,
    selected: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
) {
    val label =
        stringResource(
            when (profile) {
                DietaryProfile.OMNIVORE -> R.string.diet_omnivore
                DietaryProfile.VEGETARIAN -> R.string.diet_vegetarian
                DietaryProfile.VEGAN -> R.string.diet_vegan
                DietaryProfile.PESCATARIAN -> R.string.diet_pescatarian
            },
        )
    ChoiceRow(label, selected, showDivider, onSelect)
}

/** One option of a single-choice list: label, a check when selected, hairlines between rows. */
@Composable
internal fun ChoiceRow(
    label: String,
    selected: Boolean,
    showDivider: Boolean,
    onSelect: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Column {
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics { this.selected = selected }
                .pressScale(role = Role.RadioButton, onClick = onSelect),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = KatekiTheme.type.body, color = colors.ink, modifier = Modifier.weight(1f))
            if (selected) Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    BasicTextField(
        state = rememberSyncedTextFieldState(value, onValueChange),
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = keyboardOptions,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorator = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style = type.body, color = colors.placeholder, maxLines = 1)
                field()
            }
        },
    )
}

@Composable
internal fun TargetFields(
    targets: Targets,
    onChange: (Targets) -> Unit,
) {
    val fields =
        listOf(
            Triple(stringResource(R.string.target_kcal), targets.kcal) { v: Int -> targets.copy(kcal = v) },
            Triple(stringResource(R.string.target_protein), targets.protein) { v: Int -> targets.copy(protein = v) },
            Triple(stringResource(R.string.target_carbs), targets.carbs) { v: Int -> targets.copy(carbs = v) },
            Triple(stringResource(R.string.target_fat), targets.fat) { v: Int -> targets.copy(fat = v) },
        )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        fields.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (label, value, update) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary, maxLines = 1)
                        Spacer(Modifier.height(6.dp))
                        NumberField(value, onValue = { onChange(update(it)) })
                    }
                }
            }
        }
    }
}

/** A small field for a positive whole number, in tabular figures. */
@Composable
internal fun NumberField(
    value: Int,
    onValue: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val state =
        rememberSyncedTextFieldState(value.toString()) { text ->
            text.toIntOrNull()?.takeIf { it > 0 }?.let(onValue)
        }
    BasicTextField(
        state = state,
        inputTransformation = DigitsOnly,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = KatekiTheme.type.macro.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
        decorator = { field ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.field)
                    .border(1.dp, colors.rule, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) { field() }
        },
    )
}

private const val MAX_DIGITS = 5

private val DigitsOnly =
    InputTransformation.maxLengthReject(MAX_DIGITS).then {
        if (!asCharSequence().all(Char::isDigit)) revertAllChanges()
    }

/**
 * Health Connect, two switches: meals mirrored out (write-only), and body weight synced both ways.
 * Turning one on checks that Health Connect is there and asks for its permissions; a refusal
 * leaves it off and says why.
 */
@Composable
private fun HealthSection(
    settings: UserSettings,
    actions: SettingsActions,
) {
    var problem by remember { mutableStateOf<Int?>(null) }
    Column {
        SectionTitle(stringResource(R.string.settings_health))
        Text(stringResource(R.string.settings_health_body), style = KatekiTheme.type.small, color = KatekiTheme.colors.inkSecondary)
        HealthSwitch(
            label = stringResource(R.string.health_meals),
            enabled = settings.healthConnect,
            permissions = HealthConnectSink.PERMISSIONS.toImmutableSet(),
            onChange = actions::onHealthConnectChange,
            onProblem = { problem = it },
        )
        HealthSwitch(
            label = stringResource(R.string.health_weight),
            enabled = settings.healthWeight,
            permissions = HealthConnectWeights.PERMISSIONS.toImmutableSet(),
            onChange = actions::onHealthWeightChange,
            onProblem = { problem = it },
        )
        problem?.let {
            Text(
                stringResource(it),
                style = KatekiTheme.type.small,
                color = KatekiTheme.colors.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun HealthSwitch(
    label: String,
    enabled: Boolean,
    permissions: ImmutableSet<String>,
    onChange: (Boolean) -> Unit,
    onProblem: (Int?) -> Unit,
) {
    val context = LocalContext.current
    val request =
        rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
            if (granted.containsAll(permissions)) {
                onProblem(null)
                onChange(true)
            } else {
                onProblem(R.string.health_denied)
            }
        }
    Text(
        label,
        style = KatekiTheme.type.label,
        color = KatekiTheme.colors.inkSecondary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
    SegmentedSwitch(
        segments = persistentListOf(Segment(stringResource(R.string.health_off)), Segment(stringResource(R.string.health_on))),
        selectedIndex = if (enabled) 1 else 0,
        onSelect = { index ->
            when {
                index == 0 -> onChange(false)
                HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE -> request.launch(permissions)
                else -> onProblem(R.string.health_unavailable)
            }
        },
        showCheck = false,
    )
}
