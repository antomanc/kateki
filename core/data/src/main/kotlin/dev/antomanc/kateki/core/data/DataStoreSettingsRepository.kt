package dev.antomanc.kateki.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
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
            prefs[ONBOARDING_DONE] = next.onboardingDone
            prefs[LOCAL_FAST_PATH] = next.localFastPath
            prefs[TRAINING_ENABLED] = next.trainingTargets.enabled
            prefs[TRAINING_KCAL] = next.trainingTargets.training.kcal
            prefs[TRAINING_PROTEIN] = next.trainingTargets.training.protein
            prefs[TRAINING_CARBS] = next.trainingTargets.training.carbs
            prefs[TRAINING_FAT] = next.trainingTargets.training.fat
            prefs[TRAINING_DAYS] =
                next.trainingTargets.trainingDays
                    .sorted()
                    .joinToString(",")
            prefs[ADAPTIVE_ENABLED] = next.adaptive.enabled
            prefs[ADAPTIVE_SHOW_ON_DAY] = next.adaptive.showTrendOnDay
            prefs[ADAPTIVE_GOAL_MODE] = next.adaptive.goalMode.name
            prefs[ADAPTIVE_WEEKLY_RATE] = next.adaptive.weeklyRateKg
            prefs[ADAPTIVE_PROTEIN_PER_KG] = next.adaptive.proteinPerKg
            val ai = next.ai
            if (ai == null) {
                prefs.remove(AI_PROVIDER)
                prefs.remove(AI_MODEL)
                prefs.remove(AI_BASE_URL)
                prefs.remove(AI_FAST_MODEL)
            } else {
                prefs[AI_PROVIDER] = ai.provider.name
                prefs[AI_MODEL] = ai.model
                prefs[AI_BASE_URL] = ai.baseUrl
                val fast = ai.fastModel?.trim()?.takeIf { it.isNotEmpty() }
                if (fast == null) prefs.remove(AI_FAST_MODEL) else prefs[AI_FAST_MODEL] = fast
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
            onboardingDone = this[ONBOARDING_DONE] ?: defaults.onboardingDone,
            localFastPath = this[LOCAL_FAST_PATH] ?: defaults.localFastPath,
            trainingTargets = toTrainingTargets(),
            adaptive = toAdaptiveSettings(),
        )

    private fun Preferences.toAdaptiveSettings(): AdaptiveSettings {
        val base = defaults.adaptive
        return AdaptiveSettings(
            enabled = this[ADAPTIVE_ENABLED] ?: base.enabled,
            showTrendOnDay = this[ADAPTIVE_SHOW_ON_DAY] ?: base.showTrendOnDay,
            goalMode = enumOr(this[ADAPTIVE_GOAL_MODE], base.goalMode),
            weeklyRateKg = this[ADAPTIVE_WEEKLY_RATE] ?: base.weeklyRateKg,
            proteinPerKg = this[ADAPTIVE_PROTEIN_PER_KG] ?: base.proteinPerKg,
        )
    }

    private fun Preferences.toTrainingTargets(): dev.antomanc.kateki.core.model.TrainingTargets {
        val base = defaults.trainingTargets
        val days =
            this[TRAINING_DAYS]
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in 1..DAYS_IN_WEEK } }
                ?.toSet()
                ?: base.trainingDays
        return dev.antomanc.kateki.core.model.TrainingTargets(
            enabled = this[TRAINING_ENABLED] ?: base.enabled,
            training =
                Targets(
                    kcal = this[TRAINING_KCAL] ?: base.training.kcal,
                    protein = this[TRAINING_PROTEIN] ?: base.training.protein,
                    carbs = this[TRAINING_CARBS] ?: base.training.carbs,
                    fat = this[TRAINING_FAT] ?: base.training.fat,
                ),
            trainingDays = days,
        )
    }

    private fun Preferences.toAiConfig(): AiConfig? {
        val provider = AiProvider.entries.firstOrNull { it.name == this[AI_PROVIDER] } ?: return null
        return AiConfig(
            provider = provider,
            model = this[AI_MODEL] ?: provider.suggestedModel.orEmpty(),
            baseUrl = this[AI_BASE_URL] ?: provider.defaultBaseUrl.orEmpty(),
            fastModel = this[AI_FAST_MODEL]?.takeIf { it.isNotBlank() },
        )
    }

    companion object {
        const val FILE_NAME = "settings.preferences_pb"
        private const val DAYS_IN_WEEK = 7

        /** SPEC §3.4 defaults: follow the system theme, omnivore, the default targets. */
        val DEFAULTS =
            UserSettings(
                theme = ThemePreference.SYSTEM,
                diet = DietPreferences(DietaryProfile.OMNIVORE),
                targets = Targets.DEFAULT,
                onboardingDone = false,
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
        private val AI_FAST_MODEL = stringPreferencesKey("ai_fast_model")
        private val KNOWS_ITEM_GESTURES = booleanPreferencesKey("knows_item_gestures")
        private val HEALTH_CONNECT = booleanPreferencesKey("health_connect")
        private val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val LOCAL_FAST_PATH = booleanPreferencesKey("local_fast_path")
        private val TRAINING_ENABLED = booleanPreferencesKey("training_enabled")
        private val TRAINING_KCAL = intPreferencesKey("training_kcal")
        private val TRAINING_PROTEIN = intPreferencesKey("training_protein_g")
        private val TRAINING_CARBS = intPreferencesKey("training_carbs_g")
        private val TRAINING_FAT = intPreferencesKey("training_fat_g")
        private val TRAINING_DAYS = stringPreferencesKey("training_days")
        private val ADAPTIVE_ENABLED = booleanPreferencesKey("adaptive_enabled")
        private val ADAPTIVE_SHOW_ON_DAY = booleanPreferencesKey("adaptive_show_on_day")
        private val ADAPTIVE_GOAL_MODE = stringPreferencesKey("adaptive_goal_mode")
        private val ADAPTIVE_WEEKLY_RATE = doublePreferencesKey("adaptive_weekly_rate_kg")
        private val ADAPTIVE_PROTEIN_PER_KG = doublePreferencesKey("adaptive_protein_per_kg")

        private inline fun <reified E : Enum<E>> enumOr(
            name: String?,
            fallback: E,
        ): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}
