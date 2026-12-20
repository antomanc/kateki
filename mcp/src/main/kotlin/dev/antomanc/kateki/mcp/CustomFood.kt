package dev.antomanc.kateki.mcp

import androidx.sqlite.SQLiteConnection
import dev.antomanc.kateki.core.sync.SyncJson
import dev.antomanc.kateki.core.sync.SyncMealItem
import dev.antomanc.kateki.core.sync.SyncSnapshotV1
import dev.antomanc.kateki.core.sync.SyncValidation
import dev.antomanc.kateki.core.sync.SyncValidationResult
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.bool
import dev.antomanc.kateki.mcp.McpToolExecutor.Companion.str
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.util.UUID

/** Caller attribution stays on the server. Phone rows carry an opaque key and unverified macros only. */
@Serializable
internal data class CustomFood(val item: SyncMealItem, val provenance: JsonObject, val saved: Boolean) {
    fun insert(db: SQLiteConnection, epoch: String) {
        db.prepare("INSERT INTO custom_foods(ref, epoch, saved, food_json) VALUES (?, ?, ?, ?)").use {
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
            typicalGrams = item.grams,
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
): SyncMealItem? {
    if ("save_to_pantry" in obj && obj.bool("save_to_pantry") == null) return null
    if ("source" !in obj && obj.bool("save_to_pantry") != true) return item
    if ((obj.str("ref") ?: "ai") != "ai") return null
    val source = obj["source"] as? JsonObject ?: return null
    if (source.str("type") !in setOf("label", "estimate", "web", "off")) return null
    if (source.keys.any { it !in setOf("type", "barcode", "note", "url") || source.str(it).isNullOrBlank() }) return null
    if (source.toString().length > MAX_SOURCE_LENGTH || source.str("barcode")?.all(Char::isDigit) == false) return null
    val attributed = item.copy(foodKey = "custom:${UUID.randomUUID()}")
    foods += CustomFood(attributed, source, obj.bool("save_to_pantry") == true)
    return attributed
}
