package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.diary.badge
import dev.antomanc.kateki.ui.shared.NumberField
import dev.antomanc.kateki.ui.shared.SectionTitle
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.roundToInt

/**
 * The portions Kateki learned from the user's corrections, the ones its prompts start from: each
 * can be set by hand or forgotten. Rows follow the usuals above them; one at a time is edited.
 */
@Composable
internal fun FoodMemorySection(
    memories: ImmutableList<FoodMemory>,
    onUpdateGrams: (String, Int) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var editState by rememberSaveable(stateSaver = FoodMemoryEditSaver) { mutableStateOf<FoodMemoryEditState>(FoodMemoryEditState.Idle) }
    Column(modifier) {
        SectionTitle(stringResource(R.string.settings_memory))
        Text(stringResource(R.string.settings_memory_body), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        memories.forEachIndexed { index, memory ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            val editing = (editState as? FoodMemoryEditState.Editing)?.takeIf { it.canonicalKey == memory.canonicalKey }
            if (editing != null) {
                EditingRow(
                    memory = memory,
                    draftGrams = editing.draftGrams,
                    onDraft = { editState = editing.copy(draftGrams = it) },
                    onSave = {
                        onUpdateGrams(memory.canonicalKey, editing.draftGrams)
                        editState = FoodMemoryEditState.Idle
                    },
                    onCancel = { editState = FoodMemoryEditState.Idle },
                )
            } else {
                MemoryRow(
                    memory = memory,
                    onEdit = { editState = FoodMemoryEditState.Editing(memory.canonicalKey, memory.typicalGrams.roundToInt()) },
                    onDelete = {
                        if ((editState as? FoodMemoryEditState.Editing)?.canonicalKey == memory.canonicalKey) {
                            editState = FoodMemoryEditState.Idle
                        }
                        onDelete(memory.canonicalKey)
                    },
                )
            }
        }
    }
}

@Composable
private fun MemoryRow(
    memory: FoodMemory,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val grams = stringResource(R.string.unit_g)
    val subtitle = listOfNotNull("${memory.typicalGrams.roundToInt()} $grams", memory.weightState.badge()).joinToString(" · ")
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(memory.preferredName, style = type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp))
        }
        RowIcon(
            InkIcons.Edit,
            stringResource(R.string.memory_edit, memory.preferredName),
            onEdit,
            Modifier.testTag("memory_edit_${memory.canonicalKey}"),
        )
        RowIcon(InkIcons.Trash, stringResource(R.string.memory_remove, memory.preferredName), onDelete)
    }
}

@Composable
private fun EditingRow(
    memory: FoodMemory,
    draftGrams: Int,
    onDraft: (Int) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val saveLabel = stringResource(R.string.memory_save)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            memory.preferredName,
            style = type.body,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        NumberField(
            value = draftGrams,
            onValue = onDraft,
            modifier = Modifier.width(72.dp).semantics { contentDescription = memory.preferredName },
        )
        Text(stringResource(R.string.unit_g), style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(start = 6.dp))
        RowIcon(InkIcons.Close, stringResource(R.string.supplement_cancel), onCancel)
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colors.ink)
                .pressScale(onClickLabel = saveLabel, onClick = onSave)
                .semantics { contentDescription = saveLabel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Check, contentDescription = null, tint = colors.canvas, modifier = Modifier.size(18.dp))
        }
    }
}

/** A 44dp icon button in Muted Ink, as on the usuals' rows. */
@Composable
private fun RowIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .pressScale(onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = KatekiTheme.colors.inkSecondary, modifier = Modifier.size(18.dp))
    }
}

/** The portion being edited, kept across a fold or a rotation. */
private val FoodMemoryEditSaver: Saver<FoodMemoryEditState, Any> =
    listSaver(
        save = { state ->
            when (state) {
                FoodMemoryEditState.Idle -> emptyList()
                is FoodMemoryEditState.Editing -> listOf(state.canonicalKey, state.draftGrams)
            }
        },
        restore = { values ->
            if (values.isEmpty()) FoodMemoryEditState.Idle else FoodMemoryEditState.Editing(values[0] as String, values[1] as Int)
        },
    )
