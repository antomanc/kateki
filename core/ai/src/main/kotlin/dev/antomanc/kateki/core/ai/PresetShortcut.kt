package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.PersonalFoods

/**
 * SPEC §5.1 fast path: words that name a saved meal exactly log it without a call, so it works
 * without a provider too. A photo always goes to the model.
 */
class PresetShortcut(
    private val personal: PersonalFoods,
    private val ids: IdSource,
) {
    suspend fun match(input: MealInput): MealEstimate? {
        if (input.photoUri != null) return null
        val name = input.text.trim()
        if (name.isEmpty()) return null
        val preset = personal.presets().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        return MealEstimate(
            title = preset.name,
            items = preset.items.map { it.copy(id = ids.next()) },
            photo = preset.photo,
        )
    }
}
