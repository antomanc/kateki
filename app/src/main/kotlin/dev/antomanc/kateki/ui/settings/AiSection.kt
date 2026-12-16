package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.ChoiceRow
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme

private const val MAX_SUGGESTIONS = 5
private const val GEMINI_KEY_TAG = "gemini_key"
private const val GEMINI_API_KEY_URL = "https://aistudio.google.com/apikey"

/** Identifiers, not words: no autocorrect, no capitals. */
private val IdentifierKeyboard =
    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)

/**
 * Bring your own key: the provider, its key (stored encrypted, never shown again), the model,
 * and for a custom server its address. Checking the key lists the provider's models, which
 * then complete the model field.
 */
@Composable
fun AiSection(
    state: AiSettingsState,
    actions: AiSettingsActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    // A provider already set up shows as one line; the form opens on a tap. Decided once the saved
    // settings are read, and then kept, so the form stays open while it is being filled in.
    var expanded by rememberSaveable(state.isLoaded) { mutableStateOf(!state.isConfigured) }
    Column(modifier) {
        SectionTitle(stringResource(R.string.ai_title))
        Text(stringResource(R.string.ai_body), style = KatekiTheme.type.small, color = colors.inkSecondary)
        if (!state.isLoaded) return@Column
        val configured = state.provider
        if (!expanded && configured != null) {
            AiSummary(providerName(configured), state.model) { expanded = true }
            return@Column
        }
        if (!state.isConfigured) {
            AiStartHint(Modifier.padding(top = 8.dp))
        }
        Column(Modifier.padding(top = 6.dp).selectableGroup()) {
            AiProvider.entries.forEachIndexed { index, provider ->
                ChoiceRow(providerName(provider), state.provider == provider, showDivider = index > 0) {
                    actions.onProviderSelect(provider)
                }
            }
        }
        val provider = state.provider
        if (provider != null) {
            if (provider == AiProvider.CUSTOM) {
                FieldLabel(stringResource(R.string.ai_server))
                PillField(
                    state.baseUrl,
                    actions::onBaseUrlChange,
                    stringResource(R.string.ai_server_hint),
                    keyboardOptions = IdentifierKeyboard,
                )
                if (state.baseUrl.isNotEmpty() && !state.serverValid) {
                    Text(stringResource(R.string.ai_server_invalid), style = KatekiTheme.type.small, color = colors.error)
                }
            }
            FieldLabel(stringResource(if (provider.needsKey) R.string.ai_key else R.string.ai_key_optional))
            if (state.hasKey) SavedKey(actions::onApiKeyClear) else KeyField(actions::onApiKeySave)
            FieldLabel(stringResource(R.string.ai_model))
            PillField(state.model, actions::onModelChange, stringResource(R.string.ai_model_hint), keyboardOptions = IdentifierKeyboard)
            ModelSuggestions(state.check, state.model, actions::onModelChange)
            FieldLabel(stringResource(R.string.ai_fast_model))
            PillField(
                state.fastModel,
                actions::onFastModelChange,
                stringResource(R.string.ai_fast_model_hint),
                keyboardOptions = IdentifierKeyboard,
            )
            if (state.fastModel.isNotBlank()) ModelSuggestions(state.check, state.fastModel, actions::onFastModelChange)
            Text(
                stringResource(R.string.ai_fast_model_body),
                style = KatekiTheme.type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
            CheckLine(state, provider, actions::onCheck)
        }
    }
}

@Composable
private fun AiStartHint(modifier: Modifier = Modifier) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val uriHandler = LocalUriHandler.current
    val hint = stringResource(R.string.ai_start_hint)
    val linkLabel = stringResource(R.string.ai_get_gemini_key)
    val linkStyle = TextLinkStyles(SpanStyle(color = colors.ink, textDecoration = TextDecoration.Underline))
    val text =
        remember(hint, linkLabel, linkStyle, uriHandler) {
            buildAnnotatedString {
                append(hint)
                append("  ")
                withLink(LinkAnnotation.Clickable(GEMINI_KEY_TAG, linkStyle) { uriHandler.openUri(GEMINI_API_KEY_URL) }) {
                    append(linkLabel)
                }
            }
        }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("·", style = type.label, color = colors.inkSecondary)
        Text(text, style = type.small, color = colors.inkSecondary)
    }
}

@Composable
private fun AiSummary(
    provider: String,
    model: String,
    onExpand: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val label = stringResource(R.string.ai_change)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(top = 6.dp)
            .pressScale(onClickLabel = label, onClick = onExpand)
            .testTag("ai_summary"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(provider, style = KatekiTheme.type.body, color = colors.ink)
            Text(model, style = KatekiTheme.type.label, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(label, style = KatekiTheme.type.small, color = colors.ink)
    }
}

@Composable
internal fun providerName(provider: AiProvider): String =
    stringResource(
        when (provider) {
            AiProvider.ANTHROPIC -> R.string.provider_anthropic
            AiProvider.GEMINI -> R.string.provider_gemini
            AiProvider.OPENAI -> R.string.provider_openai
            AiProvider.OPENROUTER -> R.string.provider_openrouter
            AiProvider.CUSTOM -> R.string.provider_custom
        },
    )

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = KatekiTheme.type.label,
        color = KatekiTheme.colors.inkSecondary,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

/** A masked field; the key leaves it only to be encrypted, and the field is cleared after. */
@Composable
private fun KeyField(onSave: (String) -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val field = rememberTextFieldState()
    val hint = stringResource(R.string.ai_key_hint)

    fun save() {
        val key = field.text.toString()
        if (key.isBlank()) return
        onSave(key)
        field.edit { replace(0, length, "") }
    }
    BasicSecureTextField(
        state = field,
        textStyle = type.body.copy(color = colors.ink),
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        onKeyboardAction = { save() },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        decorator = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.rule, CircleShape)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (field.text.isEmpty()) Text(hint, style = type.body, color = colors.placeholder, maxLines = 1)
                    inner()
                }
                if (field.text.isNotBlank()) TextAction(stringResource(R.string.ai_key_save), onClick = ::save)
            }
        },
    )
}

@Composable
private fun SavedKey(onRemove: () -> Unit) {
    val colors = KatekiTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .border(1.dp, colors.rule, CircleShape)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("••••••••", style = KatekiTheme.type.label, color = colors.ink)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.ai_key_saved),
            style = KatekiTheme.type.small,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f),
        )
        TextAction(stringResource(R.string.ai_key_remove), onClick = onRemove, color = colors.inkSecondary)
    }
}

/** The provider's models that match what is typed, until the field holds one of them exactly. */
@Composable
private fun ModelSuggestions(
    check: KeyCheck,
    currentModel: String,
    onPick: (String) -> Unit,
) {
    val models = (check as? KeyCheck.Valid)?.models ?: return
    val matches =
        remember(models, currentModel) {
            if (currentModel in
                models
            ) {
                emptyList()
            } else {
                models.filter { it.contains(currentModel, ignoreCase = true) }.take(MAX_SUGGESTIONS)
            }
        }
    if (matches.isEmpty()) return
    val colors = KatekiTheme.colors
    Column(Modifier.padding(top = 6.dp)) {
        matches.forEachIndexed { index, model ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            Text(
                model,
                style = KatekiTheme.type.label,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .pressScale { onPick(model) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** Whether the provider answers with this key: checking, connected with N models, or why not. */
@Composable
private fun CheckLine(
    state: AiSettingsState,
    provider: AiProvider,
    onCheck: () -> Unit,
) {
    val canCheck = (state.hasKey || !provider.needsKey) && state.serverValid && state.baseUrl.isNotBlank()
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        when (val check = state.check) {
            KeyCheck.Idle -> {
                Spacer(Modifier.weight(1f))
                if (canCheck) TextAction(stringResource(R.string.ai_check), onCheck)
            }

            KeyCheck.Checking -> {
                Text(stringResource(R.string.ai_checking), style = type.small, color = colors.inkSecondary)
            }

            is KeyCheck.Valid -> {
                Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    pluralStringResource(R.plurals.ai_check_ok, check.models.size, check.models.size),
                    style = type.small,
                    color = colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (canCheck) TextAction(stringResource(R.string.ai_check), onCheck)
            }

            is KeyCheck.Failed -> {
                Text(
                    stringResource(checkProblem(check.reason)),
                    style = type.small,
                    color = colors.error,
                    modifier = Modifier.weight(1f),
                )
                TextAction(stringResource(R.string.ai_check_retry), onCheck)
            }
        }
    }
}

private fun checkProblem(reason: EstimationErrorReason): Int =
    when (reason) {
        EstimationErrorReason.AUTH -> R.string.ai_check_auth

        EstimationErrorReason.RATE_LIMIT -> R.string.ai_check_rate

        EstimationErrorReason.OFFLINE -> R.string.ai_check_offline

        EstimationErrorReason.TIMEOUT -> R.string.ai_check_timeout

        EstimationErrorReason.NOT_CONFIGURED,
        EstimationErrorReason.PROVIDER,
        EstimationErrorReason.UNREADABLE,
        -> R.string.ai_check_provider
    }

@Composable
private fun TextAction(
    label: String,
    onClick: () -> Unit,
    color: Color = KatekiTheme.colors.ink,
) {
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(18.dp))
            .pressScale(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = KatekiTheme.type.smallMedium, color = color)
    }
}
