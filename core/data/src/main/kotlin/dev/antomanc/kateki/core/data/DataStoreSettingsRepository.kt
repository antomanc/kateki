package dev.antomanc.kateki.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.antomanc.kateki.core.data.plan.LegacyTargets
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/** User preferences in DataStore (SPEC §3.4). Missing or unknown values fall back to [defaults]. */
class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val defaults: UserSettings = DEFAULTS,
) : SettingsRepository {
    override val settings: Flow<UserSettings> = store.data.map { it.toSettings() }.distinctUntilChanged()

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        store.edit { prefs ->
            val current = prefs.toSettings()
            val next = transform(current)
            prefs[THEME] = next.theme.name
            prefs[WEIGHT_UNIT] = next.units.weight.name
            prefs[HEIGHT_UNIT] = next.units.height.name
            prefs[FOOD_UNIT] = next.units.food.name
            prefs[TIMELINE_HOURS_MODE] = next.diaryDisplay.hoursMode.name
            prefs[TIMELINE_DENSITY] = next.diaryDisplay.density.name
            prefs[QUICK_ADD_TELEMETRY] = next.diaryDisplay.quickAddTelemetry.name
            prefs[FOOD_ICON_STYLE] = next.diaryDisplay.iconStyle.name
            prefs[SHOW_ROW_MACROS] = next.diaryDisplay.showRowMacros
            prefs[SHOW_ROW_QUANTITY] = next.diaryDisplay.showRowQuantity
            prefs[SHOW_QUICK_EDIT_PENCIL] = next.diaryDisplay.showQuickEditPencil
            prefs.putOrRemove(
                FOOD_ICON_OVERRIDES,
                next.diaryDisplay.iconOverrides
                    .takeIf { it.isNotEmpty() }
                    ?.let(::encodeStringMap),
            )
            prefs.putOrRemove(PREFERRED_FOODS, next.preferredFoods.takeIf { it.isNotEmpty() }?.let(::encodeStringMap))
            prefs[DIET] = next.diet.profile.name
            prefs[NOTES] = next.diet.notes
            prefs[KNOWS_ITEM_GESTURES] = next.knowsItemGestures
            prefs[KNOWS_MACRO_CLOSER] = next.knowsMacroCloser
            prefs[HEALTH_CONNECT] = next.healthConnect
            prefs[HEALTH_WEIGHT] = next.healthWeight
            prefs[HEALTH_STEPS] = next.healthSteps
            prefs[APP_FUNCTIONS] = next.appFunctions
            prefs[ONBOARDING_DONE] = next.onboardingDone
            writePlan(prefs, next.plan)
            // Untouched supplements keep their stored text, even one this version cannot read.
            if (next.supplements != current.supplements) prefs[SUPPLEMENTS] = encodeSupplements(next.supplements)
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
            preferredFoods = decodeStringMap(this[PREFERRED_FOODS]),
            theme = enumOr(this[THEME], defaults.theme),
            units =
                if (asMap().isEmpty()) {
                    defaults.units
                } else {
                    MeasurementUnits(
                        weight = enumOr(this[WEIGHT_UNIT], MeasurementUnits().weight),
                        height = enumOr(this[HEIGHT_UNIT], MeasurementUnits().height),
                        food = enumOr(this[FOOD_UNIT], MeasurementUnits().food),
                    )
                },
            diet =
                DietPreferences(
                    profile = enumOr(this[DIET], defaults.diet.profile),
                    notes = this[NOTES] ?: defaults.diet.notes,
                ),
            ai = toAiConfig() ?: defaults.ai,
            knowsItemGestures = this[KNOWS_ITEM_GESTURES] ?: defaults.knowsItemGestures,
            knowsMacroCloser = this[KNOWS_MACRO_CLOSER] ?: defaults.knowsMacroCloser,
            healthConnect = this[HEALTH_CONNECT] ?: defaults.healthConnect,
            healthWeight = this[HEALTH_WEIGHT] ?: defaults.healthWeight,
            healthSteps = this[HEALTH_STEPS] ?: defaults.healthSteps,
            appFunctions = this[APP_FUNCTIONS] ?: defaults.appFunctions,
            onboardingDone = this[ONBOARDING_DONE] ?: defaults.onboardingDone,
            plan = toPlan(),
            supplements = decodeSupplements(this[SUPPLEMENTS]),
            diaryDisplay =
                DiaryDisplayPreferences(
                    hoursMode = enumOr(this[TIMELINE_HOURS_MODE], defaults.diaryDisplay.hoursMode),
                    density = enumOr(this[TIMELINE_DENSITY], defaults.diaryDisplay.density),
                    quickAddTelemetry = enumOr(this[QUICK_ADD_TELEMETRY], defaults.diaryDisplay.quickAddTelemetry),
                    iconStyle = enumOr(this[FOOD_ICON_STYLE], defaults.diaryDisplay.iconStyle),
                    showRowMacros = this[SHOW_ROW_MACROS] ?: defaults.diaryDisplay.showRowMacros,
                    showRowQuantity = this[SHOW_ROW_QUANTITY] ?: defaults.diaryDisplay.showRowQuantity,
                    showQuickEditPencil = this[SHOW_QUICK_EDIT_PENCIL] ?: defaults.diaryDisplay.showQuickEditPencil,
                    iconOverrides = decodeStringMap(this[FOOD_ICON_OVERRIDES]),
                ),
        )

    private fun writePlan(
        prefs: MutablePreferences,
        plan: PlanSettings,
    ) {
        prefs[PLAN_MODE] = plan.mode.name
        prefs.putOrRemove(SEX, plan.profile.sex?.name)
        prefs.putOrRemove(BIRTH_YEAR, plan.profile.birthYear)
        prefs.putOrRemove(HEIGHT_CM, plan.profile.heightCm)
        prefs.putOrRemove(ACTIVITY, plan.profile.activity?.name)
        prefs.putOrRemove(EXPERIENCE, plan.profile.experience?.name)
        prefs.putOrRemove(BODY_FAT_PCT, plan.profile.bodyFatPct)
        prefs[GOAL_DIRECTION] = plan.goal.direction.name
        prefs[GOAL_RATE_PCT] = plan.goal.weeklyRatePct
        prefs.putOrRemove(GOAL_TARGET_KG, plan.goal.targetWeightKg)
        prefs[PROTEIN_PER_KG] = plan.proteinPerKg
        prefs[MACRO_STYLE] = plan.macroStyle.name
        prefs[CUSTOM_FAT] = plan.customFat
        prefs[CHECK_IN_DAY] = plan.checkInDay.value
        prefs.putOrRemove(LAST_CHECK_IN, plan.lastCheckIn?.toString())
        prefs[AUTO_MACROS] = plan.autoMacros
        prefs.putOrRemove(DISMISSED_GUARDRAILS, plan.dismissedGuardrails.takeIf { it.isNotEmpty() }?.let(::encodeDismissals))
        prefs.putOrRemove(REVIEWS, plan.intakeReviews.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(it) })
    }

    /** Before the plan was saved for the first time, an old weight goal still says what it wants. */
    private fun Preferences.toPlan(): PlanSettings {
        val base = defaults.plan
        if (this[PLAN_MODE] == null) return legacyTargets().applyTo(base.copy(proteinPerKg = this[PROTEIN_PER_KG] ?: base.proteinPerKg))
        return PlanSettings(
            mode = enumOr(this[PLAN_MODE], base.mode),
            profile =
                BodyProfile(
                    sex = this[SEX]?.let { name -> Sex.entries.firstOrNull { it.name == name } },
                    birthYear = this[BIRTH_YEAR],
                    heightCm = this[HEIGHT_CM],
                    activity = this[ACTIVITY]?.let { name -> ActivityLevel.entries.firstOrNull { it.name == name } },
                    experience = this[EXPERIENCE]?.let { name -> TrainingExperience.entries.firstOrNull { it.name == name } },
                    bodyFatPct = this[BODY_FAT_PCT],
                ),
            goal =
                PlanGoal(
                    direction = enumOr(this[GOAL_DIRECTION], base.goal.direction),
                    weeklyRatePct = this[GOAL_RATE_PCT] ?: base.goal.weeklyRatePct,
                    targetWeightKg = this[GOAL_TARGET_KG],
                ),
            proteinPerKg = this[PROTEIN_PER_KG] ?: base.proteinPerKg,
            macroStyle = enumOr(this[MACRO_STYLE], base.macroStyle),
            customFat = this[CUSTOM_FAT] ?: base.customFat,
            checkInDay = this[CHECK_IN_DAY]?.let { DayOfWeek.entries.getOrNull(it - 1) } ?: base.checkInDay,
            lastCheckIn = this[LAST_CHECK_IN]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            autoMacros = this[AUTO_MACROS] ?: base.autoMacros,
            dismissedGuardrails = decodeDismissals(this[DISMISSED_GUARDRAILS]),
            intakeReviews = this[REVIEWS]?.let { Json.decodeFromString<Map<String, IntakeReview>>(it) }.orEmpty(),
        )
    }

    /**
     * The targets stored before the plan (up to Room schema 2). The database migration turns them
     * into the first budget; the keys are only read, never written again.
     */
    suspend fun legacyTargets(): LegacyTargets = store.data.first().legacyTargets()

    private fun Preferences.legacyTargets(): LegacyTargets {
        val base = LegacyTargets()

        fun targets(
            kcal: Preferences.Key<Int>,
            protein: Preferences.Key<Int>,
            carbs: Preferences.Key<Int>,
            fat: Preferences.Key<Int>,
            fallback: Targets,
        ) = Targets(
            this[kcal] ?: fallback.kcal,
            this[protein] ?: fallback.protein,
            this[carbs] ?: fallback.carbs,
            this[fat] ?: fallback.fat,
        )
        return LegacyTargets(
            rest = targets(KCAL, PROTEIN, CARBS, FAT, base.rest),
            trainingEnabled = this[TRAINING_ENABLED] ?: false,
            training = targets(TRAINING_KCAL, TRAINING_PROTEIN, TRAINING_CARBS, TRAINING_FAT, base.training),
            trainingDays =
                this[TRAINING_DAYS]
                    ?.split(",")
                    ?.mapNotNull { it.trim().toIntOrNull()?.takeIf { d -> d in 1..DAYS_IN_WEEK } }
                    ?.toSet()
                    ?: base.trainingDays,
            goalMode = this[GOAL_MODE],
            goalRateKg = this[GOAL_WEEKLY_RATE] ?: 0.0,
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

        /** SPEC §3.5 defaults: follow the system theme, omnivore, a manual plan. */
        val DEFAULTS =
            UserSettings(
                theme = ThemePreference.SYSTEM,
                diet = DietPreferences(DietaryProfile.OMNIVORE),
                onboardingDone = false,
            )

        fun create(file: File, country: String = ""): DataStoreSettingsRepository =
            DataStoreSettingsRepository(
                PreferenceDataStoreFactory.create(produceFile = { file }),
                DEFAULTS.copy(units = MeasurementUnits.forRegion(country)),
            )

        private val WEIGHT_UNIT = stringPreferencesKey("weight_unit")
        private val HEIGHT_UNIT = stringPreferencesKey("height_unit")
        private val FOOD_UNIT = stringPreferencesKey("food_unit")
        private val TIMELINE_HOURS_MODE = stringPreferencesKey("timeline_hours_mode")
        private val TIMELINE_DENSITY = stringPreferencesKey("timeline_density")
        private val QUICK_ADD_TELEMETRY = stringPreferencesKey("quick_add_telemetry")
        private val FOOD_ICON_STYLE = stringPreferencesKey("food_icon_style")
        private val SHOW_ROW_MACROS = booleanPreferencesKey("show_row_macros")
        private val SHOW_ROW_QUANTITY = booleanPreferencesKey("show_row_quantity")
        private val SHOW_QUICK_EDIT_PENCIL = booleanPreferencesKey("show_quick_edit_pencil")
        private val PREFERRED_FOODS = stringPreferencesKey("preferred_foods")
        private val FOOD_ICON_OVERRIDES = stringPreferencesKey("food_icon_overrides")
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
        private val KNOWS_MACRO_CLOSER = booleanPreferencesKey("knows_macro_closer")
        private val HEALTH_CONNECT = booleanPreferencesKey("health_connect")
        private val HEALTH_STEPS = booleanPreferencesKey("health_steps")
        private val HEALTH_WEIGHT = booleanPreferencesKey("health_weight")
        private val APP_FUNCTIONS = booleanPreferencesKey("app_functions")
        private val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val TRAINING_ENABLED = booleanPreferencesKey("training_enabled")
        private val TRAINING_KCAL = intPreferencesKey("training_kcal")
        private val TRAINING_PROTEIN = intPreferencesKey("training_protein_g")
        private val TRAINING_CARBS = intPreferencesKey("training_carbs_g")
        private val TRAINING_FAT = intPreferencesKey("training_fat_g")
        private val TRAINING_DAYS = stringPreferencesKey("training_days")
        private val GOAL_MODE = stringPreferencesKey("goal_mode")
        private val GOAL_WEEKLY_RATE = doublePreferencesKey("goal_weekly_rate_kg")
        private val PLAN_MODE = stringPreferencesKey("plan_mode")
        private val SEX = stringPreferencesKey("profile_sex")
        private val BIRTH_YEAR = intPreferencesKey("profile_birth_year")
        private val HEIGHT_CM = intPreferencesKey("profile_height_cm")
        private val ACTIVITY = stringPreferencesKey("profile_activity")
        private val GOAL_DIRECTION = stringPreferencesKey("goal_direction")
        private val GOAL_RATE_PCT = doublePreferencesKey("goal_rate_pct")
        private val GOAL_TARGET_KG = doublePreferencesKey("goal_target_kg")
        private val PROTEIN_PER_KG = doublePreferencesKey("goal_protein_per_kg")
        private val MACRO_STYLE = stringPreferencesKey("macro_style")
        private val CUSTOM_FAT = booleanPreferencesKey("custom_fat")
        private val CHECK_IN_DAY = intPreferencesKey("check_in_day")
        private val LAST_CHECK_IN = stringPreferencesKey("last_check_in")
        private val EXPERIENCE = stringPreferencesKey("profile_experience")
        private val BODY_FAT_PCT = doublePreferencesKey("profile_body_fat_pct")
        private val AUTO_MACROS = booleanPreferencesKey("auto_macros")
        private val DISMISSED_GUARDRAILS = stringPreferencesKey("dismissed_guardrails")
        private val REVIEWS = stringPreferencesKey("intake_reviews")
        private val SUPPLEMENTS = stringPreferencesKey("supplements")

        private val DismissalMap = MapSerializer(String.serializer(), Int.serializer())
        private val StringMap = MapSerializer(String.serializer(), String.serializer())

        private fun encodeStringMap(overrides: Map<String, String>): String = Json.encodeToString(StringMap, overrides)

        private fun decodeStringMap(json: String?): Map<String, String> {
            if (json == null) return emptyMap()
            return try {
                Json.decodeFromString(StringMap, json)
            } catch (_: SerializationException) {
                emptyMap()
            } catch (_: IllegalArgumentException) {
                emptyMap()
            }
        }

        private fun encodeDismissals(dismissed: Map<String, Int>): String = Json.encodeToString(DismissalMap, dismissed)

        /** The acknowledged guardrails; a value this version cannot read gives none, so they simply show again. */
        private fun decodeDismissals(json: String?): Map<String, Int> {
            if (json == null) return emptyMap()
            return try {
                Json.decodeFromString(DismissalMap, json)
            } catch (_: SerializationException) {
                emptyMap()
            } catch (_: IllegalArgumentException) {
                emptyMap()
            }
        }

        private fun <T> MutablePreferences.putOrRemove(
            key: Preferences.Key<T>,
            value: T?,
        ) {
            if (value == null) remove(key) else set(key, value)
        }

        private inline fun <reified E : Enum<E>> enumOr(
            name: String?,
            fallback: E,
        ): E = enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}
