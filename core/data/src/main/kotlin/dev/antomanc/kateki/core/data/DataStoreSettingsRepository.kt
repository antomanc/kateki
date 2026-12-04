package dev.antomanc.kateki.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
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
            prefs[KNOWS_ITEM_GESTURES] = next.knowsItemGestures
            prefs[HEALTH_CONNECT] = next.healthConnect
            val ai = next.ai
            if (ai == null) {
                prefs.remove(AI_PROVIDER)
                prefs.remove(AI_MODEL)
                prefs.remove(AI_BASE_URL)
            } else {
                prefs[AI_PROVIDER] = ai.provider.name
                prefs[AI_MODEL] = ai.model
                prefs[AI_BASE_URL] = ai.baseUrl
            }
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
            ai = toAiConfig() ?: defaults.ai,
            knowsItemGestures = this[KNOWS_ITEM_GESTURES] ?: defaults.knowsItemGestures,
            healthConnect = this[HEALTH_CONNECT] ?: defaults.healthConnect,
        )

    private fun Preferences.toAiConfig(): AiConfig? {
        val provider = AiProvider.entries.firstOrNull { it.name == this[AI_PROVIDER] } ?: return null
        return AiConfig(
            provider = provider,
            model = this[AI_MODEL] ?: provider.suggestedModel.orEmpty(),
            baseUrl = this[AI_BASE_URL] ?: provider.defaultBaseUrl.orEmpty(),
        )
    }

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
        private val AI_PROVIDER = stringPreferencesKey("ai_provider")
        private val AI_MODEL = stringPreferencesKey("ai_model")
        private val AI_BASE_URL = stringPreferencesKey("ai_base_url")
        private val KNOWS_ITEM_GESTURES = booleanPreferencesKey("knows_item_gestures")
        private val HEALTH_CONNECT = booleanPreferencesKey("health_connect")

        private inline fun <reified E : Enum<E>> enumOr(
            name: String?,
            fallback: E,
        ): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}
