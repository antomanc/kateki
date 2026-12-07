package dev.antomanc.kateki.core.data.db

import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient

// Nutrients on disk: a JSON object of Nutrient.key to amount, in the nutrient's unit. A key
// missing from the object is unknown; a null column or field was never looked up.

/** Nutrients by their stable key; keys this version does not know are dropped. */
internal fun Micronutrients.toKeyed(): Map<String, Double> = amounts.entries.associate { it.key.key to it.value }

internal fun Map<String, Double>?.toMicronutrients(): Micronutrients =
    if (this == null) {
        Micronutrients.UNKNOWN
    } else {
        Micronutrients(entries.mapNotNull { (key, value) -> Nutrient.fromKey(key)?.let { it to value } }.toMap())
    }

internal fun encodeNutrients(micros: Micronutrients): String = StorageJson.encodeToString(micros.toKeyed())

internal fun decodeNutrients(json: String?): Micronutrients =
    json
        ?.let {
            StorageJson.decodeFromString<Map<String, Double>>(it)
        }.toMicronutrients()
