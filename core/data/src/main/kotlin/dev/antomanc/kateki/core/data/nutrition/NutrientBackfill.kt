package dev.antomanc.kateki.core.data.nutrition

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.ItemJson
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.MemoryValuesJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.db.decodeNutrients
import dev.antomanc.kateki.core.data.db.encodeNutrients
import dev.antomanc.kateki.core.data.db.toKeyed
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.WeightConversion
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate

/** A meal by its day, as the diary addresses it. */
data class MealRef(
    val date: LocalDate,
    val mealId: Long,
)

/**
 * Fills in the nutrients of rows written before they existed (schema 3, backups before version
 * 4). An item whose food key points at the nutrition core or the barcode cache takes that food's
 * values, restated for the item's weight state as the estimate did; any other item (an AI
 * estimate) is marked as knowing none. Every row it sees stops being null, so after the first
 * run it finds nothing to do.
 */
class NutrientBackfill(
    private val database: KatekiDatabase,
    private val foods: FoodSearch,
) {
    private val dao = database.nutrientBackfill()
    private val offCache = database.offCache()

    private data class Food(
        val micros: Micronutrients,
        val weightState: WeightState,
        val yieldFactor: Double?,
    )

    /** A row to rewrite: its JSON as read, which the write must still find, and its filled JSON. */
    private class Rewrite(
        val id: Long,
        val read: String,
        val filled: String,
    )

    /** The rows to rewrite. */
    private class Updates(
        val items: List<Pair<MealItemEntity, Micronutrients>>,
        val presets: List<Rewrite>,
        val memories: List<Rewrite>,
        val clarifications: List<Rewrite>,
    ) {
        fun isEmpty(): Boolean = items.isEmpty() && presets.isEmpty() && memories.isEmpty() && clarifications.isEmpty()
    }

    /**
     * Fills every null row; returns the ready meals whose items gained nutrients. The lookups run
     * outside the write, so each write applies only if its row is still the one read: an edit, an
     * answered question or a restore in between wins over the backfill.
     */
    suspend fun run(): List<MealRef> {
        val lookup = Lookup()
        val updates = Updates(lookup.items(), lookup.presets(), lookup.memories(), lookup.clarifications())
        if (updates.isEmpty()) return emptyList()
        val written =
            database.useWriterConnection { connection ->
                connection.immediateTransaction {
                    updates.presets.forEach { dao.setPresetItems(it.id, it.read, it.filled) }
                    updates.memories.forEach { dao.setMemoryValues(it.id, it.read, it.filled) }
                    updates.clarifications.forEach { dao.setClarification(it.id, it.read, it.filled) }
                    val changed = mutableListOf<Pair<MealItemEntity, Micronutrients>>()
                    for (update in updates.items) {
                        val item = update.first
                        val json = encodeNutrients(update.second)
                        if (dao.setItemNutrients(item.id, item.foodDbId, item.weightState, json) > 0) changed += update
                    }
                    changed
                }
            }
        val gained =
            written
                .filterNot { it.second.isEmpty() }
                .map { it.first.mealId }
                .distinct()
        return dao
            .meals(gained)
            .filter { it.status == MealStatus.READY }
            .map { MealRef(LocalDate.parse(it.dateKey), it.id) }
    }

    /** One run's reads, with its own cache of the foods it looked up: no state outlives a run. */
    private inner class Lookup {
        private val known = mutableMapOf<String, Food?>()

        suspend fun items() = dao.itemsWithoutNutrients().map { it to micros(it.foodDbId, it.weightState) }

        suspend fun presets() =
            dao.presets().mapNotNull { preset ->
                fill(StorageJson.decodeFromString(ItemList, preset.itemsJson))?.let {
                    Rewrite(preset.id, preset.itemsJson, StorageJson.encodeToString(ItemList, it))
                }
            }

        suspend fun memories() =
            dao.memories().mapNotNull { memory ->
                val values = StorageJson.decodeFromString(MemoryValuesJson.serializer(), memory.macrosPer100gJson)
                if (values.nutrients != null) return@mapNotNull null
                val micros = micros(memory.foodDbId ?: memory.canonicalKey, memory.weightState)
                val filled = values.copy(nutrients = micros.toKeyed())
                Rewrite(memory.id, memory.macrosPer100gJson, StorageJson.encodeToString(MemoryValuesJson.serializer(), filled))
            }

        suspend fun clarifications() =
            dao.mealsWithClarification().mapNotNull { meal ->
                val json = meal.clarificationJson ?: return@mapNotNull null
                val question = StorageJson.decodeFromString(ClarificationJson.serializer(), json)
                val options = question.options.map { option -> fill(option.items)?.let { option.copy(items = it) } ?: option }
                if (options == question.options) {
                    null
                } else {
                    Rewrite(meal.id, json, StorageJson.encodeToString(ClarificationJson.serializer(), question.copy(options = options)))
                }
            }

        /** The items with their nutrients filled, or null when none needed it. */
        private suspend fun fill(items: List<ItemJson>): List<ItemJson>? {
            if (items.none { it.nutrients == null }) return null
            return items.map { item ->
                if (item.nutrients != null) item else item.copy(nutrients = micros(item.key, item.state).toKeyed())
            }
        }

        /** The per-100 g nutrients of the food behind [key], restated for [state]; none when unknown. */
        private suspend fun micros(
            key: String?,
            state: WeightState,
        ): Micronutrients {
            val food = key?.let { food(it) } ?: return Micronutrients.UNKNOWN
            val factor = WeightConversion.densityFactor(food.weightState, state, food.yieldFactor) ?: 1.0
            return food.micros * factor
        }

        private suspend fun food(key: String): Food? {
            if (key in known) return known[key]
            val found =
                when {
                    key.startsWith(OFF_PREFIX) -> {
                        offCache.find(key.removePrefix(OFF_PREFIX))?.let {
                            Food(decodeNutrients(it.nutrientsPer100gJson), WeightState.AS_SERVED, null)
                        }
                    }

                    CORE_PREFIXES.any { key.startsWith(it) } -> {
                        foods.find(key)?.let { Food(it.micronutrientsPer100g, it.weightState, it.yieldFactor) }
                    }

                    else -> {
                        null
                    }
                }
            known[key] = found
            return found
        }
    }

    private companion object {
        const val OFF_PREFIX = "off_"
        val CORE_PREFIXES = listOf("usda_", "cur_", "crea_")
        val ItemList = ListSerializer(ItemJson.serializer())
    }
}
