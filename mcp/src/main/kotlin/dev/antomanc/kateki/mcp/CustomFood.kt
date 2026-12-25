package dev.antomanc.kateki.mcp

import androidx.sqlite.SQLiteConnection
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.sync.LABEL_NUTRIENTS
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.UUID
import kotlin.math.abs

private const val MIN_TYPICAL_GRAMS = 1.0
private const val MACRO_MATCH_EPSILON = 0.1

/** Caller attribution stays on the server. Phone rows carry an opaque key and unverified macros only. */
@Serializable
internal data class CustomFood(val item: SyncMealItem, val provenance: JsonObject, val saved: Boolean) {
    fun insert(db: SQLiteConnection, epoch: String) {
        db.prepare("INSERT OR REPLACE INTO custom_foods(ref, epoch, saved, food_json) VALUES (?, ?, ?, ?)").use {
            it.bindAll(item.foodKey, epoch, saved, SyncJson.encodeToString(serializer(), this))
            it.step()
        }
    }

    fun hit() =
        SearchFoodHit(
            ref = item.foodKey,
            name = item.name,
            category = "Custom",
            source = item.source,
            weightState = item.weightState,
            kcalPer100g = item.kcalPer100g,
            proteinPer100g = item.proteinPer100g,
            carbsPer100g = item.carbsPer100g,
            fatPer100g = item.fatPer100g,
            typicalGrams = item.grams.takeIf { it > MIN_TYPICAL_GRAMS },
            provenance = provenance,
            nutrientsPer100g = item.nutrientsPer100g,
        )
}

internal suspend fun StateStore.savedFoods(epoch: String): List<CustomFood> =
    withDb { db ->
        db.prepare("SELECT food_json FROM custom_foods WHERE epoch = ? AND saved = 1 ORDER BY rowid DESC").use { st ->
            st.bindAll(epoch)
            buildList { while (st.step()) add(SyncJson.decodeFromString(CustomFood.serializer(), st.getText(0))) }
        }
    }

internal suspend fun StateStore.customFoods(epoch: String, refs: List<String>): Map<String, CustomFood> {
    val keys = refs.filter { it.startsWith("custom:") }.distinct()
    if (keys.isEmpty()) return emptyMap()
    return withDb { db ->
        db.prepare("SELECT food_json FROM custom_foods WHERE epoch = ? AND ref = ?").use { st ->
            buildMap {
                for (key in keys) {
                    st.bindAll(epoch, key)
                    if (st.step()) put(key, SyncJson.decodeFromString(CustomFood.serializer(), st.getText(0)))
                    st.reset()
                }
            }
        }
    }
}

internal suspend fun StateStore.resolve(
    resolver: FoodResolver,
    input: McpMealItemInput,
    snapshot: SyncSnapshotV1?,
): SyncValidationResult<SyncMealItem> {
    val ref = input.ref ?: return resolver.resolveItem(input, snapshot)
    if (!ref.startsWith("custom:")) return resolver.resolveItem(input, snapshot)
    val food =
        snapshot?.let { customFoods(it.syncEpoch, listOf(ref))[ref] }?.takeIf { it.saved }
            ?: return SyncValidationResult.Invalid("Unknown saved food.")
    if (input.weightState != null && input.weightState != food.item.weightState) {
        return SyncValidationResult.Invalid("Saved food weight state differs.")
    }
    return SyncValidation.validateItem(food.item.copy(grams = input.grams, isAddedFat = input.isAddedFat))
}

private const val MAX_SOURCE_LENGTH = 1024

internal fun attributedItem(
    obj: JsonObject,
    item: SyncMealItem,
    foods: MutableList<CustomFood>,
    snapshot: SyncSnapshotV1,
    existingSaved: MutableList<CustomFood> = mutableListOf(),
): SyncMealItem? {
    val labeled = labelItem(obj, item, snapshot)
    if ("save_to_pantry" in obj && obj.bool("save_to_pantry") == null) return null
    if ("source" !in obj && obj.bool("save_to_pantry") != true) return item
    val source = validAttributionSource(obj) ?: return null
    val existing = findMatchingSaved(existingSaved, labeled, source)
    val foodKey = existing?.item?.foodKey ?: "custom:${UUID.randomUUID()}"
    val attributed = labeled.copy(foodKey = foodKey)
    val shouldSave = existing != null || obj.bool("save_to_pantry") == true
    val storedGrams =
        if (attributed.grams <= MIN_TYPICAL_GRAMS && existing != null && existing.item.grams > MIN_TYPICAL_GRAMS) {
            existing.item.grams
        } else {
            attributed.grams
        }
    val stored = CustomFood(attributed.copy(grams = storedGrams), source, shouldSave)
    foods += stored
    if (shouldSave) {
        existingSaved.removeAll { it.item.foodKey == foodKey }
        existingSaved += stored
    }
    return attributed
}

private fun validAttributionSource(obj: JsonObject): JsonObject? {
    if ((obj.str("ref") ?: "ai") != "ai") return null
    val source = obj["source"] as? JsonObject ?: return null
    val validType = source.str("type") in setOf("label", "estimate", "web", "off")
    val validKeys = source.keys.all { it in setOf("type", "barcode", "note", "url") && !source.str(it).isNullOrBlank() }
    val validBarcode = source.str("barcode")?.all(Char::isDigit) != false
    return source.takeIf { validType && validKeys && validBarcode && source.toString().length <= MAX_SOURCE_LENGTH }
}

private fun findMatchingSaved(
    saved: List<CustomFood>,
    item: SyncMealItem,
    source: JsonObject,
): CustomFood? {
    val barcode = source.str("barcode")
    if (!barcode.isNullOrBlank()) {
        saved
            .firstOrNull {
                it.provenance.str("barcode") == barcode && it.item.weightState == item.weightState
            }?.let { return it }
    }
    val normalizedName = item.name.trim().lowercase()
    return saved.firstOrNull {
        it.item.name
            .trim()
            .lowercase() == normalizedName &&
            it.item.weightState == item.weightState &&
            abs(it.item.kcalPer100g - item.kcalPer100g) <= MACRO_MATCH_EPSILON &&
            abs(it.item.proteinPer100g - item.proteinPer100g) <= MACRO_MATCH_EPSILON &&
            abs(it.item.carbsPer100g - item.carbsPer100g) <= MACRO_MATCH_EPSILON &&
            abs(it.item.fatPer100g - item.fatPer100g) <= MACRO_MATCH_EPSILON
    }
}

private fun labelItem(obj: JsonObject, item: SyncMealItem, snapshot: SyncSnapshotV1): SyncMealItem {
    val sourceType = (obj["source"] as? JsonObject)?.str("type")
    val raw = obj["label_nutrients_per_100g"]
    if (raw == null) {
        return if (sourceType == "label" && LABEL_NUTRIENTS in snapshot.capabilities) {
            item.copy(source = NutritionSource.USER_LABEL)
        } else {
            item
        }
    }
    if (LABEL_NUTRIENTS !in snapshot.capabilities) throw WriteConflict("UNSUPPORTED", "Update and sync the phone to use label nutrients.")
    if (raw !is JsonObject || raw.isEmpty() || sourceType != "label") {
        invalid("Provide explicit label data.")
    }
    val values =
        raw.mapValues { (id, value) ->
            if (Nutrient.fromKey(id) == null) invalid("Unknown nutrient ID.")
            (value as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 } ?: invalid("Invalid nutrient amount.")
        }
    return item.copy(source = NutritionSource.USER_LABEL, nutrientsPer100g = values)
}

internal fun SQLiteConnection.savedProducts(epoch: String): Map<String, String> =
    prepare("SELECT ref,food_json FROM custom_foods WHERE epoch=? AND saved=1").use { st ->
        st.bindAll(epoch)
        buildMap { while (st.step()) put(st.getText(0), st.getText(1)) }
    }

internal fun SQLiteConnection.restoreProducts(snapshot: SyncSnapshotV1) {
    for ((ref, json) in snapshot.agentMemory.filterKeys { it.startsWith("custom:") }) {
        if (!validSavedProduct(ref, json)) continue
        prepare("INSERT OR REPLACE INTO custom_foods(ref,epoch,saved,food_json) VALUES(?,?,1,?)").use {
            it.bindAll(ref, snapshot.syncEpoch, json)
            it.step()
        }
    }
}

private fun validSavedProduct(ref: String, json: String): Boolean {
    val food = runCatching { SyncJson.decodeFromString(CustomFood.serializer(), json) }.getOrNull() ?: return false
    val custom = food.item.source in setOf(NutritionSource.USER_LABEL, NutritionSource.AI_ESTIMATE)
    if (!food.saved || food.item.foodKey != ref || !custom) return false
    return SyncValidation.validateItem(food.item) == SyncValidationResult.Valid(food.item)
}
