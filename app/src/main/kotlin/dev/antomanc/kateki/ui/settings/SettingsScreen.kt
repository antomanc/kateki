package dev.antomanc.kateki.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.data.health.HealthConnectSink
import dev.antomanc.kateki.core.data.health.HealthConnectWeights
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.ChoiceRow
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.shared.ToastHost
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.launch

private val Gutter = 22.dp
private val MaxContentWidth = 640.dp

/** Settings sections that own their state: AI, optional Agent Sync, backup and release controls. */
@Immutable
class SettingsSlots(
    val ai: @Composable () -> Unit,
    val backup: @Composable () -> Unit,
    val remoteSync: (@Composable () -> Unit)? = null,
    val pendingUpdate: Boolean = false,
    val release: (@Composable () -> Unit)? = null,
)

/** The settings tab, one scrolling column (centred and capped in width on the inner display). */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    slots: SettingsSlots,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val scroll = rememberScrollState()
    val positions = remember { mutableStateMapOf<SettingsPart, Int>() }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val still = LocalReducedMotion.current
    var indexOpen by remember { mutableStateOf(false) }
    val jump: (Int) -> Unit = { offset ->
        indexOpen = false
        focus.clearFocus()
        scope.launch {
            if (still) scroll.scrollTo(offset) else scroll.animateScrollTo(offset, Motion.ease(320))
        }
    }
    Box(modifier.fillMaxSize().background(colors.canvas), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = MaxContentWidth)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Gutter)
                .then(if (indexOpen) Modifier.semantics { hideFromAccessibility() } else Modifier),
        ) {
            SettingsHeading {
                focus.clearFocus()
                indexOpen = true
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(bottom = 20.dp),
            ) {
                SettingsSections(state, actions, slots, positions, jump)
            }
        }
        SettingsIndex(visible = indexOpen, positions = positions, onClose = { indexOpen = false }, onJump = jump)
        // Renaming or deleting a usual, or editing or forgetting a portion, confirms (and undoes) here.
        ToastHost(
            toast = state.toast,
            onTimeout = actions::onToastTimeout,
            modifier = Modifier.align(Alignment.BottomCenter),
            bottomPadding = 16.dp,
            onAction = { toastId, _ -> actions.onToastAction(toastId) },
        )
    }
}

@Composable
private fun SettingsSections(
    state: SettingsUiState,
    actions: SettingsActions,
    slots: SettingsSlots,
    positions: SnapshotStateMap<SettingsPart, Int>,
    jump: (Int) -> Unit,
) {
    val settings = state.settings
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        if (slots.pendingUpdate) {
            InkButton(
                stringResource(R.string.release_pending),
                onClick = { positions[SettingsPart.RELEASE]?.let(jump) },
                modifier = Modifier.fillMaxWidth(),
                kind = InkButtonKind.SECONDARY,
            )
        }
        // A provider error opens this tab; keep the setup action at the top.
        IndexAnchor(SettingsPart.AI, positions)
        slots.ai()

        IndexAnchor(SettingsPart.THEME, positions)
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

        IndexAnchor(SettingsPart.UNITS, positions)
        SectionTitle(stringResource(R.string.settings_units))
        UnitChoices(actions::onUnitsChange)

        IndexAnchor(SettingsPart.DIET, positions)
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

        IndexAnchor(SettingsPart.SUPPLEMENTS, positions)
        SupplementsSection(
            settings.supplements.filter { it.isActive }.toImmutableList(),
            actions::onSaveSupplement,
            actions::onDeleteSupplement,
        )

        IndexAnchor(SettingsPart.HEALTH, positions)
        HealthSection(settings, actions)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            IndexAnchor(SettingsPart.ASSISTANT, positions)
            AssistantSection(settings.appFunctions, actions::onAppFunctionsChange)
        }

        slots.remoteSync?.let {
            IndexAnchor(SettingsPart.AGENT_SYNC, positions)
            it()
        }

        if (state.presets.isNotEmpty()) {
            IndexAnchor(SettingsPart.USUALS, positions)
            UsualsManagementSection(state.presets, actions::onRenamePreset, actions::onDeletePreset)
        }

        if (state.memories.isNotEmpty()) {
            IndexAnchor(SettingsPart.PRODUCTS, positions)
            FoodMemorySection(state.memories, actions::onDeleteMemory)
        }

        IndexAnchor(SettingsPart.BACKUP, positions)
        slots.backup()

        slots.release?.let {
            IndexAnchor(SettingsPart.RELEASE, positions)
            it()
        }
        IndexAnchor(SettingsPart.APPS, positions)
        OtherAppsSection()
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
    var editState by rememberSaveable(stateSaver = UsualEditSaver) { mutableStateOf<UsualEditState>(UsualEditState.Idle) }

    Column {
        SectionTitle(stringResource(R.string.settings_usuals))
        Text(stringResource(R.string.settings_usuals_body), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        presets.forEachIndexed { index, preset ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            val renaming = (editState as? UsualEditState.Renaming)?.takeIf { it.presetId == preset.id }
            if (renaming != null) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillField(
                        value = renaming.draft,
                        onValueChange = { editState = renaming.copy(draft = it) },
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
                                onRenamePreset(preset.id, renaming.draft)
                                editState = UsualEditState.Idle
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
                                editState = UsualEditState.Renaming(preset.id, preset.name)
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

/** Opt-in switch for Android AppFunctions (Android 16+), letting on-device assistants query and log locally. */
@Composable
private fun AssistantSection(
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Column {
        SectionTitle(stringResource(R.string.settings_assistant))
        Text(
            stringResource(R.string.settings_assistant_body),
            style = KatekiTheme.type.small,
            color = KatekiTheme.colors.inkSecondary,
        )
        Spacer(Modifier.height(12.dp))
        SegmentedSwitch(
            segments = persistentListOf(Segment(stringResource(R.string.health_off)), Segment(stringResource(R.string.health_on))),
            selectedIndex = if (enabled) 1 else 0,
            onSelect = { index -> onChange(index == 1) },
            showCheck = false,
        )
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

/** The usual being renamed, kept across a fold or a rotation. */
private val UsualEditSaver: Saver<UsualEditState, Any> =
    listSaver(
        save = { state ->
            when (state) {
                UsualEditState.Idle -> emptyList()
                is UsualEditState.Renaming -> listOf(state.presetId, state.draft)
            }
        },
        restore = { values ->
            if (values.isEmpty()) UsualEditState.Idle else UsualEditState.Renaming(values[0] as Long, values[1] as String)
        },
    )
