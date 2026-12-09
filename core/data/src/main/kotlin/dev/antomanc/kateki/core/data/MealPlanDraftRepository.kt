package dev.antomanc.kateki.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.antomanc.kateki.core.data.db.ItemJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.db.toJson
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.model.MealPlanDraft
import dev.antomanc.kateki.core.model.MealPlanProposal
import dev.antomanc.kateki.core.model.MealPlanTarget
import dev.antomanc.kateki.core.model.MealPlanTurn
import dev.antomanc.kateki.core.model.PlannedBarcodeProduct
import dev.antomanc.kateki.core.model.PlannedIngredient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.File

/**
 * The meal planner's session for one day. It lives on this device only: outside Room (no schema
 * version) and outside backups, and a new day starts without it.
 */
interface MealPlanDraftRepository {
    /** The draft saved for [dateKey] (`YYYY-MM-DD`); null when there is none or it belongs to another day. */
    fun observe(dateKey: String): Flow<MealPlanDraft?>

    suspend fun save(draft: MealPlanDraft)

    suspend fun clear()
}

/** The draft as JSON in its own preferences file; one that cannot be read is no draft. */
class DataStoreMealPlanDraftRepository(
    private val store: DataStore<Preferences>,
) : MealPlanDraftRepository {
    override fun observe(dateKey: String): Flow<MealPlanDraft?> =
        store.data
            .map { prefs -> decodeDraft(prefs[DRAFT])?.takeIf { it.dateKey == dateKey } }
            .distinctUntilChanged()

    override suspend fun save(draft: MealPlanDraft) {
        store.edit { it[DRAFT] = encodeDraft(draft) }
    }

    override suspend fun clear() {
        store.edit { it.remove(DRAFT) }
    }

    companion object {
        const val FILE_NAME = "meal_plan_draft.preferences_pb"
        private val DRAFT = stringPreferencesKey("draft")

        /** A file that is no longer a preferences file starts over empty rather than failing the planner. */
        fun create(file: File): DataStoreMealPlanDraftRepository =
            DataStoreMealPlanDraftRepository(
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { file },
                ),
            )
    }
}

// The draft on disk holds its own small DTOs, like the Room JSON columns, so a refactor of the
// domain model never silently changes what is stored.

@Serializable
internal data class MealPlanDraftJson(
    val dateKey: String,
    val target: TargetJson,
    val scanned: List<ScannedJson> = emptyList(),
    val excluded: List<String> = emptyList(),
    val history: List<TurnJson> = emptyList(),
    val proposal: ProposalJson? = null,
    /** The target [proposal] was planned for; absent in drafts saved before it was kept. */
    val plannedTarget: TargetJson? = null,
)

/** [mode] is `FREE`, `REMAINING_TODAY` or `CUSTOM`; the numbers are a custom target's. */
@Serializable
internal data class TargetJson(
    val mode: String,
    val kcal: Int? = null,
    val protein: Int? = null,
    val carbs: Int? = null,
    val fat: Int? = null,
)

@Serializable
internal data class ScannedJson(
    val barcode: String,
    val item: ItemJson,
    val pinned: Boolean = false,
)

@Serializable
internal data class PlannedJson(
    val item: ItemJson,
    val pinned: Boolean = false,
)

@Serializable
internal data class TurnJson(
    val instruction: String,
    val photo: Boolean = false,
    val note: String = "",
)

@Serializable
internal data class ProposalJson(
    val title: String,
    val items: List<PlannedJson>,
    val note: String = "",
)

internal fun encodeDraft(draft: MealPlanDraft): String =
    StorageJson.encodeToString(
        MealPlanDraftJson(
            dateKey = draft.dateKey,
            target = draft.target.toJson(),
            scanned = draft.scannedProducts.map { ScannedJson(it.barcode, it.item.toJson(), it.pinned) },
            excluded = draft.excludedNames,
            history = draft.history.map { TurnJson(it.instruction, it.hadPhoto, it.assistantNote) },
            proposal =
                draft.proposal?.let { proposal ->
                    ProposalJson(proposal.title, proposal.items.map { PlannedJson(it.item.toJson(), it.pinned) }, proposal.note)
                },
            plannedTarget = draft.plannedTarget?.toJson(),
        ),
    )

/** The stored draft; null when there is none, or it cannot be read as it was meant (a target this version does not know). */
internal fun decodeDraft(json: String?): MealPlanDraft? {
    val dto = json?.let(::parseDraft) ?: return null
    val target = dto.target.toModel() ?: return null
    return MealPlanDraft(
        dateKey = dto.dateKey,
        target = target,
        scannedProducts = dto.scanned.map { PlannedBarcodeProduct(it.barcode, it.item.toModel(), it.pinned) },
        excludedNames = dto.excluded,
        history = dto.history.map { MealPlanTurn(it.instruction, it.photo, it.note) },
        proposal =
            dto.proposal?.let { proposal ->
                MealPlanProposal(proposal.title, proposal.items.map { PlannedIngredient(it.item.toModel(), it.pinned) }, proposal.note)
            },
        plannedTarget = dto.plannedTarget?.toModel(),
    )
}

private fun parseDraft(json: String): MealPlanDraftJson? =
    try {
        StorageJson.decodeFromString<MealPlanDraftJson>(json)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

private fun MealPlanTarget.toJson(): TargetJson =
    when (this) {
        MealPlanTarget.Free -> TargetJson(FREE)
        MealPlanTarget.RemainingToday -> TargetJson(REMAINING_TODAY)
        is MealPlanTarget.Custom -> TargetJson(CUSTOM, kcal, protein, carbs, fat)
    }

private fun TargetJson.toModel(): MealPlanTarget? =
    when (mode) {
        FREE -> MealPlanTarget.Free
        REMAINING_TODAY -> MealPlanTarget.RemainingToday
        CUSTOM -> MealPlanTarget.Custom(kcal, protein, carbs, fat)
        else -> null
    }

private const val FREE = "FREE"
private const val REMAINING_TODAY = "REMAINING_TODAY"
private const val CUSTOM = "CUSTOM"
