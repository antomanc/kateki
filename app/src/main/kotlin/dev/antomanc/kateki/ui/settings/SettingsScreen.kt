package dev.antomanc.kateki.ui.settings

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.data.health.HealthConnectSink
import dev.antomanc.kateki.core.data.health.HealthConnectSteps
import dev.antomanc.kateki.core.data.health.HealthConnectWeights
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodIcon
import dev.antomanc.kateki.core.model.FoodIconStyle
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.ui.components.FoodIconView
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

private val Gutter = 22.dp
private val MaxContentWidth = 640.dp
private const val SLIDE_SHARE = 5

/** Level-2 destinations reachable from the Settings hub. */
enum class SettingsSection {
    DIARY,
    APPEARANCE,
    DIET,
    PANTRY,
    AI,
    SYNC,
    DATA,
}

/** Settings sections that own their state: AI, optional Agent Sync, backup and release controls. */
@Immutable
class SettingsSlots(
    val ai: @Composable () -> Unit,
    val backup: @Composable () -> Unit,
    val remoteSync: (@Composable () -> Unit)? = null,
    val pendingUpdate: Boolean = false,
    val release: (@Composable () -> Unit)? = null,
)

/** Two-level Settings hub with thin-stroke [InkIcons], live status subtitles, and dedicated sub-pages. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    slots: SettingsSlots,
    modifier: Modifier = Modifier,
    initialSection: SettingsSection? = null,
) {
    val colors = KatekiTheme.colors
    val focus = LocalFocusManager.current
    val still = LocalReducedMotion.current
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }

    BackHandler(enabled = section != null) {
        focus.clearFocus()
        section = null
    }

    Box(modifier.fillMaxSize().background(colors.canvas), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = MaxContentWidth)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            AnimatedContent(
                targetState = section,
                transitionSpec = {
                    if (still) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val enteringSub = targetState != null
                        val dir = if (enteringSub) 1 else -1
                        (fadeIn(Motion.settle()) + slideInHorizontally(Motion.settle()) { dir * it / SLIDE_SHARE }) togetherWith
                            (fadeOut(Motion.settle()) + slideOutHorizontally(Motion.settle()) { -dir * it / SLIDE_SHARE })
                    }
                },
                label = "settings_level",
                modifier = Modifier.weight(1f),
            ) { active ->
                if (active == null) {
                    SettingsHub(
                        state = state,
                        slots = slots,
                        onOpen = { next ->
                            focus.clearFocus()
                            section = next
                        },
                    )
                } else {
                    SettingsSubPage(
                        section = active,
                        state = state,
                        actions = actions,
                        slots = slots,
                        onBack = {
                            focus.clearFocus()
                            section = null
                        },
                    )
                }
            }
        }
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
private fun SettingsHub(
    state: SettingsUiState,
    slots: SettingsSlots,
    onOpen: (SettingsSection) -> Unit,
) {
    val settings = state.settings
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type

    Column(Modifier.fillMaxSize().padding(horizontal = Gutter)) {
        Text(
            stringResource(R.string.settings_title),
            style = type.titleItalic,
            color = colors.ink,
            modifier = Modifier.padding(top = 18.dp, bottom = 10.dp).semantics { heading() },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            if (slots.pendingUpdate) {
                InkButton(
                    stringResource(R.string.release_pending),
                    onClick = { onOpen(SettingsSection.DATA) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    kind = InkButtonKind.SECONDARY,
                )
            }

            HubGroupHeader(stringResource(R.string.settings_group_diary))
            val iconStyleSummary =
                stringResource(
                    when (settings.diaryDisplay.iconStyle) {
                        FoodIconStyle.COLOR -> R.string.settings_icon_style_color
                        FoodIconStyle.INK -> R.string.settings_icon_style_ink
                        FoodIconStyle.NONE -> R.string.settings_icon_style_none
                    },
                )
            HubRow(
                icon = InkIcons.Clock,
                title = stringResource(R.string.settings_hub_diary),
                subtitle = iconStyleSummary,
                onClick = { onOpen(SettingsSection.DIARY) },
                modifier = Modifier.testTag("settings_hub_diary"),
            )
            val themeLabel =
                stringResource(
                    when (settings.theme) {
                        ThemePreference.SYSTEM -> R.string.theme_system
                        ThemePreference.WASHI -> R.string.theme_washi
                        ThemePreference.SUMI -> R.string.theme_sumi
                    },
                )
            val unitsSummary = "${settings.units.weight.name.lowercase()}, ${settings.units.food.symbol}"
            HubRow(
                icon = InkIcons.Sun,
                title = stringResource(R.string.settings_hub_appearance),
                subtitle = "$themeLabel · $unitsSummary",
                onClick = { onOpen(SettingsSection.APPEARANCE) },
                modifier = Modifier.testTag("settings_hub_appearance"),
            )

            HubGroupHeader(stringResource(R.string.settings_group_nutrition))
            val dietLabel =
                stringResource(
                    when (settings.diet.profile) {
                        DietaryProfile.OMNIVORE -> R.string.diet_omnivore
                        DietaryProfile.VEGETARIAN -> R.string.diet_vegetarian
                        DietaryProfile.VEGAN -> R.string.diet_vegan
                        DietaryProfile.PESCATARIAN -> R.string.diet_pescatarian
                    },
                )
            val activeSupps = settings.supplements.count { it.isActive }
            val dietSub =
                if (activeSupps > 0) {
                    "$dietLabel · ${stringResource(R.string.settings_supplements)}: $activeSupps"
                } else {
                    dietLabel
                }
            HubRow(
                icon = InkIcons.Leaf,
                title = stringResource(R.string.settings_hub_diet),
                subtitle = dietSub,
                onClick = { onOpen(SettingsSection.DIET) },
                modifier = Modifier.testTag("settings_hub_diet"),
            )
            val usualsCount = state.presets.size
            val productsCount = state.memories.size
            val pantrySub =
                "${stringResource(R.string.settings_usuals)}: $usualsCount · ${stringResource(R.string.settings_memory)}: $productsCount"
            HubRow(
                icon = InkIcons.Star,
                title = stringResource(R.string.settings_hub_pantry),
                subtitle = pantrySub,
                onClick = { onOpen(SettingsSection.PANTRY) },
                modifier = Modifier.testTag("settings_hub_pantry"),
            )

            HubGroupHeader(stringResource(R.string.settings_group_ai_sync))
            val aiSub =
                settings.ai?.let { "${providerName(it.provider)} · ${it.model}" }
                    ?: stringResource(R.string.settings_ai_not_set)
            HubRow(
                icon = InkIcons.Sparkles,
                title = stringResource(R.string.ai_title),
                subtitle = aiSub,
                onClick = { onOpen(SettingsSection.AI) },
                modifier = Modifier.testTag("settings_hub_ai"),
            )
            val syncSub =
                when {
                    settings.healthConnect || settings.healthWeight || settings.healthSteps -> {
                        stringResource(
                            R.string.settings_sync_summary_hc,
                        )
                    }

                    settings.appFunctions -> {
                        stringResource(R.string.settings_assistant)
                    }

                    else -> {
                        stringResource(R.string.settings_sync_summary_off)
                    }
                }
            HubRow(
                icon = InkIcons.Repeat,
                title = stringResource(R.string.settings_hub_sync),
                subtitle = syncSub,
                onClick = { onOpen(SettingsSection.SYNC) },
                modifier = Modifier.testTag("settings_hub_sync"),
            )

            HubGroupHeader(stringResource(R.string.settings_group_data))
            HubRow(
                icon = InkIcons.Download,
                title = stringResource(R.string.settings_hub_data),
                subtitle = stringResource(R.string.settings_backup),
                onClick = { onOpen(SettingsSection.DATA) },
                showDivider = false,
                modifier = Modifier.testTag("settings_hub_data"),
            )
        }
    }
}

@Composable
private fun HubGroupHeader(label: String) {
    Text(
        label.uppercase(),
        style = KatekiTheme.type.badge,
        color = KatekiTheme.colors.inkSecondary,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun HubRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .pressScale(onClickLabel = title, onClick = onClick)
                .padding(vertical = 11.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.field)
                    .border(1.dp, colors.hairline, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = type.label, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        }
    }
}

@Composable
private fun SettingsSubPage(
    section: SettingsSection,
    state: SettingsUiState,
    actions: SettingsActions,
    slots: SettingsSlots,
    onBack: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val settings = state.settings
    val title =
        stringResource(
            when (section) {
                SettingsSection.DIARY -> R.string.settings_hub_diary
                SettingsSection.APPEARANCE -> R.string.settings_hub_appearance
                SettingsSection.DIET -> R.string.settings_hub_diet
                SettingsSection.PANTRY -> R.string.settings_hub_pantry
                SettingsSection.AI -> R.string.ai_title
                SettingsSection.SYNC -> R.string.settings_hub_sync
                SettingsSection.DATA -> R.string.settings_hub_data
            },
        )
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = Gutter, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .pressScale(onClickLabel = stringResource(R.string.flow_back), onClick = onBack)
                    .testTag("settings_sub_back"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(InkIcons.ArrowLeft, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
            }
            Text(title, style = type.titleItalic, color = colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Gutter, vertical = 10.dp)
                .padding(bottom = 24.dp),
        ) {
            when (section) {
                SettingsSection.DIARY -> DiaryDisplaySection(settings, actions)
                SettingsSection.APPEARANCE -> AppearanceAndUnitsSection(settings, actions)
                SettingsSection.DIET -> DietAndSupplementsSection(settings, actions)
                SettingsSection.PANTRY -> PantrySection(state, actions)
                SettingsSection.AI -> slots.ai()
                SettingsSection.SYNC -> SyncSection(settings, actions, slots)
                SettingsSection.DATA -> DataAndAppSection(slots)
            }
        }
    }
}

@Composable
private fun DiaryDisplaySection(
    settings: UserSettings,
    actions: SettingsActions,
) {
    val display = settings.diaryDisplay
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    Column {
        // Live Timeline Tile Preview (MacroFactor-style)
        Text(
            stringResource(R.string.settings_timeline_preview_label),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.field)
                .border(1.dp, colors.hairline, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("settings_timeline_preview"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FoodIconView(icon = FoodIcon.BLUEBERRIES, style = display.iconStyle, size = 28.dp)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_timeline_preview_food), style = type.body, color = colors.ink)
                val metaParts =
                    buildList {
                        if (display.showRowMacros) add("1 P · 10 C · 0 F")
                        if (display.showRowQuantity) add("80 g")
                    }
                if (metaParts.isNotEmpty()) {
                    Text(
                        metaParts.joinToString("  ·  "),
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Text("46", style = type.rowKcal, color = colors.ink)
            if (display.showQuickEditPencil) {
                Icon(InkIcons.Edit, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }

        SectionTitle(stringResource(R.string.settings_icon_style_title))
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.settings_icon_style_color)),
                    Segment(stringResource(R.string.settings_icon_style_ink)),
                    Segment(stringResource(R.string.settings_icon_style_none)),
                ),
            selectedIndex = display.iconStyle.ordinal,
            onSelect = { idx ->
                actions.onDiaryDisplayChange(display.copy(iconStyle = FoodIconStyle.entries[idx]))
            },
            showCheck = false,
            modifier = Modifier.testTag("settings_icon_style"),
        )

        SectionTitle(stringResource(R.string.settings_row_elements_title))
        SwitchRow(
            title = stringResource(R.string.settings_row_show_macros),
            checked = display.showRowMacros,
            onToggle = { actions.onDiaryDisplayChange(display.copy(showRowMacros = it)) },
            modifier = Modifier.testTag("settings_row_macros"),
        )
        SwitchRow(
            title = stringResource(R.string.settings_row_show_quantity),
            checked = display.showRowQuantity,
            onToggle = { actions.onDiaryDisplayChange(display.copy(showRowQuantity = it)) },
            modifier = Modifier.testTag("settings_row_quantity"),
        )
        SwitchRow(
            title = stringResource(R.string.settings_row_show_pencil),
            checked = display.showQuickEditPencil,
            onToggle = { actions.onDiaryDisplayChange(display.copy(showQuickEditPencil = it)) },
            modifier = Modifier.testTag("settings_row_pencil"),
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(8.dp))
            .pressScale { onToggle(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(width = 42.dp, height = 24.dp)
                .clip(CircleShape)
                .background(if (checked) colors.ink else colors.track)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(colors.canvas))
        }
    }
}

@Composable
private fun AppearanceAndUnitsSection(
    settings: UserSettings,
    actions: SettingsActions,
) {
    Column {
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
        SectionTitle(stringResource(R.string.settings_units))
        UnitChoices(actions::onUnitsChange)
    }
}

@Composable
private fun DietAndSupplementsSection(
    settings: UserSettings,
    actions: SettingsActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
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
        SupplementsSection(
            settings.supplements.filter { it.isActive }.toImmutableList(),
            actions::onSaveSupplement,
            actions::onDeleteSupplement,
        )
    }
}

@Composable
private fun PantrySection(
    state: SettingsUiState,
    actions: SettingsActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        if (state.presets.isNotEmpty()) {
            UsualsManagementSection(state.presets, actions::onRenamePreset, actions::onDeletePreset)
        } else {
            SectionTitle(stringResource(R.string.settings_usuals))
            Text(stringResource(R.string.settings_usuals_body), style = type.small, color = colors.inkSecondary)
        }
        if (state.memories.isNotEmpty()) {
            FoodMemorySection(state.memories, actions::onDeleteMemory)
        }
    }
}

@Composable
private fun SyncSection(
    settings: UserSettings,
    actions: SettingsActions,
    slots: SettingsSlots,
) {
    Column {
        HealthSection(settings, actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            AssistantSection(settings.appFunctions, actions::onAppFunctionsChange)
        }
        slots.remoteSync?.invoke()
    }
}

@Composable
private fun DataAndAppSection(slots: SettingsSlots) {
    Column {
        slots.backup()
        slots.release?.invoke()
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
        HealthSwitch(
            label = stringResource(R.string.health_steps),
            enabled = settings.healthSteps,
            permissions = HealthConnectSteps.PERMISSIONS.toImmutableSet(),
            onChange = actions::onHealthStepsChange,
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
