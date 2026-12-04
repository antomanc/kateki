package dev.antomanc.kateki.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.File

/** User preferences in DataStore (SPEC §3.4). Missing or unknown values fall back to [defaults]. */
class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val defaults: UserSettings = DEFAULTS,
) : SettingsRepository {
    override val settings: Flow<UserSettings> = store.data.map { it.toSettings() }.distinctUntilChanged()

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        store.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs[THEME] = next.theme.name
            prefs[DIET] = next.diet.profile.name
            prefs[NOTES] = next.diet.notes
            prefs[KCAL] = next.targets.kcal
            prefs[PROTEIN] = next.targets.protein
            prefs[CARBS] = next.targets.carbs
            prefs[FAT] = next.targets.fat
        }
    }

    private fun Preferences.toSettings() =
        UserSettings(
            theme = enumOr(this[THEME], defaults.theme),
            diet =
                DietPreferences(
                    profile = enumOr(this[DIET], defaults.diet.profile),
                    notes = this[NOTES] ?: defaults.diet.notes,
                ),
            targets =
                Targets(
                    kcal = this[KCAL] ?: defaults.targets.kcal,
                    protein = this[PROTEIN] ?: defaults.targets.protein,
                    carbs = this[CARBS] ?: defaults.targets.carbs,
                    fat = this[FAT] ?: defaults.targets.fat,
                ),
        )

    companion object {
        const val FILE_NAME = "settings.preferences_pb"

        /** SPEC §3.4 defaults: follow the system theme, omnivore, the default targets. */
        val DEFAULTS =
            UserSettings(
                theme = ThemePreference.SYSTEM,
                diet = DietPreferences(DietaryProfile.OMNIVORE),
                targets = Targets.DEFAULT,
            )

        fun create(file: File): DataStoreSettingsRepository =
            DataStoreSettingsRepository(PreferenceDataStoreFactory.create(produceFile = { file }))

        private val THEME = stringPreferencesKey("theme")
        private val DIET = stringPreferencesKey("diet_profile")
        private val NOTES = stringPreferencesKey("diet_notes")
        private val KCAL = intPreferencesKey("target_kcal")
        private val PROTEIN = intPreferencesKey("target_protein_g")
        private val CARBS = intPreferencesKey("target_carbs_g")
        private val FAT = intPreferencesKey("target_fat_g")

        private inline fun <reified E : Enum<E>> enumOr(
            name: String?,
            fallback: E,
        ): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}
