package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.sync.AgentRecord
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class AgentPage(val label: Int, val section: String) {
    ACTIVITY(R.string.agent_history, "activity"),
    MEMORY(R.string.agent_aliases, "alias"),
    PREFERENCES(R.string.agent_preferences, "preference"),
    PANTRY(R.string.agent_stock, "pantry"),
}

@Composable
internal fun AgentNotebook(state: RemoteSyncUiState, actions: RemoteSyncActions) {
    var open by remember { mutableStateOf<AgentPage?>(null) }
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    AgentPage.entries.forEach { page ->
        val records = state.records.filter { it.section == page.section }.toImmutableList()
        Row(Modifier.fillMaxWidth().pressScale { open = if (open == page) null else page }.padding(vertical = 16.dp)) {
            Text(stringResource(page.label), Modifier.weight(1f), style = type.body, color = colors.ink)
            val count = if (page == AgentPage.ACTIVITY) state.activity.size else records.size
            Text("$count   " + if (open == page) "−" else "+", style = type.smallMedium, color = colors.inkSecondary)
        }
        if (open == page) {
            key(page) {
                if (page == AgentPage.ACTIVITY) ActivityList(state, actions) else RecordList(page, records, actions)
            }
        }
    }
}

@Composable
private fun ActivityList(state: RemoteSyncUiState, actions: RemoteSyncActions) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    if (state.activity.isEmpty()) Text(stringResource(R.string.agent_none), style = type.small, color = colors.inkSecondary)
    val formatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
    state.activity.forEach { event ->
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val date = runCatching { formatter.format(Instant.parse(event.createdAt)) }.getOrDefault(event.createdAt)
            val conflict = event.status in setOf("CONFLICT", "REJECTED")
            val status = statusLabels[event.status]?.let { stringResource(it) } ?: event.status
            Text("$date · $status", style = type.label, color = if (conflict) colors.error else colors.inkSecondary)
            if (event.title.isNotBlank()) Text(event.title, style = type.body, color = colors.ink)
            event.phone?.let { Text(stringResource(R.string.agent_phone_label) + "\n" + it, style = type.small, color = colors.ink) }
            event.proposal?.let { Text(stringResource(R.string.agent_proposal_label) + "\n" + it, style = type.small, color = colors.ink) }
            if (event.canUndo) {
                InkButton(
                    label = stringResource(R.string.toast_undo),
                    onClick = { actions.onUndo(event.id) },
                    enabled = state.canSyncNow,
                    kind = InkButtonKind.SECONDARY,
                )
            }
        }
    }
}

@Composable
private fun RecordList(page: AgentPage, records: ImmutableList<AgentRecord>, actions: RemoteSyncActions) {
    var selected by remember { mutableStateOf<AgentRecord?>(null) }
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    records.forEach { record ->
        Column(Modifier.fillMaxWidth().pressScale { selected = record }.padding(vertical = 12.dp)) {
            Text(record.name, style = type.body, color = colors.ink)
            val description = listOfNotNull(record.value, record.grams?.let { "$it g" }, record.expires).joinToString(" · ")
            Text(description, style = type.small, color = colors.inkSecondary)
        }
    }
    key(selected, records) {
        RecordEditor(page, selected, actions) { selected = null }
    }
}

@Composable
private fun RecordEditor(page: AgentPage, selected: AgentRecord?, actions: RemoteSyncActions, close: () -> Unit) {
    var name by remember { mutableStateOf(selected?.name.orEmpty()) }
    var value by remember { mutableStateOf(selected?.value.orEmpty()) }
    var grams by remember { mutableStateOf(selected?.grams?.toString().orEmpty()) }
    var expiry by remember { mutableStateOf(selected?.expires.orEmpty()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selected == null) {
            PillField(name, { name = it }, stringResource(R.string.agent_name), Modifier.fillMaxWidth())
        } else {
            Text(selected.name, style = KatekiTheme.type.label, color = KatekiTheme.colors.ink)
        }
        val label = if (page == AgentPage.PANTRY) R.string.agent_product else R.string.agent_value
        PillField(value, { value = it }, stringResource(label), Modifier.fillMaxWidth())
        if (page != AgentPage.PREFERENCES) PillField(grams, { grams = it }, stringResource(R.string.agent_grams), Modifier.fillMaxWidth())
        if (page == AgentPage.PANTRY) PillField(expiry, { expiry = it }, stringResource(R.string.agent_expiry), Modifier.fillMaxWidth())
        val amount = grams.replace(',', '.').toDoubleOrNull()
        val draft =
            AgentRecord(
                page.section,
                name.trim(),
                value.trim(),
                amount,
                expiry.ifBlank { null },
                selected?.packageGrams,
                selected?.category,
            )
        InkButton(
            label = stringResource(R.string.ai_key_save),
            onClick = {
                actions.onRecord(draft, false)
                close()
            },
            enabled = draft.valid() && (grams.isBlank() || amount != null),
            kind = InkButtonKind.SECONDARY,
            modifier = Modifier.fillMaxWidth(),
        )
        if (selected != null) {
            InkButton(label = stringResource(R.string.time_cancel), onClick = close, kind = InkButtonKind.SECONDARY)
            InkButton(
                label = stringResource(R.string.timeline_bulk_delete),
                onClick = {
                    actions.onRecord(selected, true)
                    close()
                },
                kind = InkButtonKind.SECONDARY,
            )
        }
    }
}

private val statusLabels =
    mapOf(
        "QUEUED" to R.string.agent_queued_label,
        "DELIVERED" to R.string.agent_delivered_label,
        "APPLIED" to R.string.agent_applied_label,
        "CANCELLED" to R.string.agent_cancelled_label,
        "CONFLICT" to R.string.agent_conflict_label,
        "REJECTED" to R.string.agent_rejected_label,
    )
