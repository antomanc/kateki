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
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The meal planner's sessions, one per date (`YYYY-MM-DD`). Lives on this device only: outside Room
 * (no schema version) and outside backups; drafts from past days are pruned automatically.
 */
interface MealPlanDraftRepository {
    /** The draft saved for [dateKey] (`YYYY-MM-DD`); null when there is none for that date. */
    fun observe(dateKey: String): Flow<MealPlanDraft?>

    suspend fun save(draft: MealPlanDraft)

    suspend fun clear(dateKey: String)
}

/** Per-date drafts as JSON in their own preferences file; unreadable entries are dropped safely. */
class DataStoreMealPlanDraftRepository(
    private val store: DataStore<Preferences>,
    private val clock: Clock = Clock.systemDefaultZone(),
) : MealPlanDraftRepository {
    override fun observe(dateKey: String): Flow<MealPlanDraft?> =
        store.data
            .map { prefs -> readDrafts(prefs)[dateKey] }
            .distinctUntilChanged()

    override suspend fun save(draft: MealPlanDraft) {
        val today = LocalDate.now(clock)
        store.edit { prefs ->
            val next = prune(readDraftDtos(prefs) + (draft.dateKey to draft.toJson()), today)
            prefs[DRAFTS] = StorageJson.encodeToString(next)
            prefs.remove(DRAFT)
        }
    }

    override suspend fun clear(dateKey: String) {
        val today = LocalDate.now(clock)
        store.edit { prefs ->
            val next = prune(readDraftDtos(prefs) - dateKey, today)
            if (next.isEmpty()) prefs.remove(DRAFTS) else prefs[DRAFTS] = StorageJson.encodeToString(next)
            prefs.remove(DRAFT)
        }
    }

    private fun readDrafts(prefs: Preferences): Map<String, MealPlanDraft> =
        readDraftDtos(prefs).mapNotNull { (key, dto) -> dto.toModel()?.let { key to it } }.toMap()

    private fun readDraftDtos(prefs: Preferences): Map<String, MealPlanDraftJson> {
        prefs[DRAFTS]?.let(::parseDraftMap)?.let { return it }
        val legacy = prefs[DRAFT]?.let(::parseDraft) ?: return emptyMap()
        return mapOf(legacy.dateKey to legacy)
    }

    private fun prune(
        drafts: Map<String, MealPlanDraftJson>,
        today: LocalDate,
    ): Map<String, MealPlanDraftJson> =
        drafts.filterKeys { key ->
            try {
                !LocalDate.parse(key).isBefore(today)
            } catch (_: DateTimeParseException) {
                false
            }
        }

    companion object {
        const val FILE_NAME = "meal_plan_draft.preferences_pb"
        private val DRAFTS = stringPreferencesKey("drafts")
        private val DRAFT = stringPreferencesKey("draft")

        /** A file that is no longer a preferences file starts over empty rather than failing the planner. */
        fun create(
            file: File,
            clock: Clock = Clock.systemDefaultZone(),
        ): DataStoreMealPlanDraftRepository =
            DataStoreMealPlanDraftRepository(
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { file },
                ),
                clock,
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

private fun MealPlanDraft.toJson(): MealPlanDraftJson =
    MealPlanDraftJson(
        dateKey = dateKey,
        target = target.toJson(),
        scanned = scannedProducts.map { ScannedJson(it.barcode, it.item.toJson(), it.pinned) },
        excluded = excludedNames,
        history = history.map { TurnJson(it.instruction, it.hadPhoto, it.assistantNote) },
        proposal =
            proposal?.let { p ->
                ProposalJson(p.title, p.items.map { PlannedJson(it.item.toJson(), it.pinned) }, p.note)
            },
        plannedTarget = plannedTarget?.toJson(),
    )

internal fun encodeDraft(draft: MealPlanDraft): String = StorageJson.encodeToString(draft.toJson())

/** The stored draft; null when there is none, or it cannot be read as it was meant (a target this version does not know). */
internal fun decodeDraft(json: String?): MealPlanDraft? = json?.let(::parseDraft)?.toModel()

private fun MealPlanDraftJson.toModel(): MealPlanDraft? {
    val target = target.toModel() ?: return null
    return MealPlanDraft(
        dateKey = dateKey,
        target = target,
        scannedProducts = scanned.map { PlannedBarcodeProduct(it.barcode, it.item.toModel(), it.pinned) },
        excludedNames = excluded,
        history = history.map { MealPlanTurn(it.instruction, it.photo, it.note) },
        proposal =
            proposal?.let { p ->
                MealPlanProposal(p.title, p.items.map { PlannedIngredient(it.item.toModel(), it.pinned) }, p.note)
            },
        plannedTarget = plannedTarget?.toModel(),
    )
}

private fun parseDraftMap(json: String): Map<String, MealPlanDraftJson>? =
    try {
        StorageJson.decodeFromString<Map<String, MealPlanDraftJson>>(json)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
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
