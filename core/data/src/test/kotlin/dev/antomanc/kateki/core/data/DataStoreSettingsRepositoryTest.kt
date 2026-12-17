package dev.antomanc.kateki.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.BodyMass
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.QuickAddTelemetryMode
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TimelineDensity
import dev.antomanc.kateki.core.model.TimelineHoursMode
import dev.antomanc.kateki.core.model.TrainingExperience
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDate

class DataStoreSettingsRepositoryTest {
    @Test
    fun mixedUnitsSurviveSettingsUpdatesAndLegacyUsersStayMetric() =
        runTest {
            val file = folder.root.resolve("units.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            val us = MeasurementUnits.forRegion("US")
            val defaults = DataStoreSettingsRepository.DEFAULTS.copy(units = us)
            val repo = DataStoreSettingsRepository(store, defaults)
            assertThat(repo.settings.first().units).isEqualTo(us)
            store.edit { it[stringPreferencesKey("theme")] = ThemePreference.SYSTEM.name }
            assertThat(repo.settings.first().units).isEqualTo(MeasurementUnits())
            val mixed = us.copy(weight = BodyMass.KG)
            repo.update { it.copy(units = mixed) }
            repo.update { it.copy(theme = ThemePreference.SUMI) }
            assertThat(DataStoreSettingsRepository(store).settings.first().units).isEqualTo(mixed)
        }

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `starts from the spec defaults`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("a.preferences_pb"))

            assertThat(repo.settings.first()).isEqualTo(DataStoreSettingsRepository.DEFAULTS)
        }

    @Test
    fun `an update is written and read back`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("b.preferences_pb"))

            repo.update { it.copy(theme = ThemePreference.SUMI, diet = it.diet.copy(DietaryProfile.VEGAN, "olio EVO")) }
            repo.update { it.copy(knowsItemGestures = true, healthConnect = true, appFunctions = true) }

            val settings = repo.settings.first()
            assertThat(settings.theme).isEqualTo(ThemePreference.SUMI)
            assertThat(settings.diet.profile).isEqualTo(DietaryProfile.VEGAN)
            assertThat(settings.diet.notes).isEqualTo("olio EVO")
            assertThat(settings.knowsItemGestures).isTrue()
            assertThat(settings.healthConnect).isTrue()
            assertThat(settings.appFunctions).isTrue()
        }

    @Test
    fun `the AI provider is saved and can be cleared`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("c.preferences_pb"))
            val config = AiConfig(AiProvider.CUSTOM, "llama", "http://10.0.0.2:8080/v1")

            repo.update { it.copy(ai = config) }
            assertThat(repo.settings.first().ai).isEqualTo(config)

            repo.update { it.copy(ai = null) }
            assertThat(repo.settings.first().ai).isNull()
        }

    @Test
    fun `persisted legacy models are not replaced by new provider suggestions`() =
        runTest {
            val file = folder.root.resolve("legacy-ai.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            store.edit {
                it[stringPreferencesKey("ai_provider")] = "GEMINI"
                it[stringPreferencesKey("ai_model")] = "gemini-3.8-flash"
                it[stringPreferencesKey("ai_fast_model")] = "gemini-2.5-flash"
            }
            val repo = DataStoreSettingsRepository(store)

            repo.update { it.copy(theme = ThemePreference.SUMI) }

            val expected = AiConfig(AiProvider.GEMINI, "gemini-3.8-flash", fastModel = "gemini-2.5-flash")
            assertThat(repo.settings.first().ai).isEqualTo(expected)
        }

    @Test
    fun `supplements are written, read back and cleared`() =
        runTest {
            val file = folder.root.resolve("s.preferences_pb")
            val repo = DataStoreSettingsRepository.create(file)
            val supplements =
                listOf(
                    Supplement(
                        1,
                        "D3",
                        mapOf(Nutrient.VITAMIN_D to 25.0),
                        setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
                        LocalDate.of(2026, 11, 1),
                    ),
                    Supplement(2, "Multi", mapOf(Nutrient.ZINC to 5.0), since = LocalDate.of(2026, 12, 1)),
                )

            repo.update { it.copy(supplements = supplements) }
            assertThat(repo.settings.first().supplements).isEqualTo(supplements)

            repo.update { it.copy(supplements = emptyList()) }
            assertThat(repo.settings.first().supplements).isEmpty()
        }

    @Test
    fun `supplements this version cannot read survive unrelated changes`() =
        runTest {
            val file = folder.root.resolve("u.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            val future = """[{"id":1,"name":"D3","doses":{"vitamin_d":25.0},"days":[9],"since":"2026-11-01"}]"""
            store.edit { it[stringPreferencesKey("supplements")] = future }
            val repo = DataStoreSettingsRepository(store)

            assertThat(repo.settings.first().supplements).isEmpty()
            repo.update { it.copy(theme = ThemePreference.SUMI) }

            assertThat(store.data.first()[stringPreferencesKey("supplements")]).isEqualTo(future)
        }

    @Test
    fun `the plan's choices are written and read back`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("d.preferences_pb"))
            val plan =
                PlanSettings(
                    mode = PlanMode.COLLABORATIVE,
                    profile = BodyProfile(Sex.UNSPECIFIED, 1990, 172, ActivityLevel.LIGHT),
                    goal = PlanGoal(GoalDirection.GAIN, 0.25, targetWeightKg = 68.5),
                    proteinPerKg = 2.2,
                    macroStyle = MacroStyle.LOWER_CARB,
                    customFat = true,
                    checkInDay = DayOfWeek.SATURDAY,
                    lastCheckIn = LocalDate.of(2026, 12, 5),
                )

            repo.update { it.copy(plan = plan) }
            assertThat(repo.settings.first().plan).isEqualTo(plan)

            repo.update { it.copy(plan = plan.copy(profile = BodyProfile(), goal = PlanGoal(), lastCheckIn = null)) }
            assertThat(
                repo.settings
                    .first()
                    .plan.profile,
            ).isEqualTo(BodyProfile())
            assertThat(
                repo.settings
                    .first()
                    .plan.lastCheckIn,
            ).isNull()
        }

    @Test
    fun `targets saved before the plan are read for the upgrade, and an old goal becomes a collaborative plan`() =
        runTest {
            val store = PreferenceDataStoreFactory.create(produceFile = { folder.root.resolve("e.preferences_pb") })
            store.edit { prefs ->
                prefs[intPreferencesKey("target_kcal")] = 2100
                prefs[intPreferencesKey("target_protein_g")] = 130
                prefs[booleanPreferencesKey("training_enabled")] = true
                prefs[intPreferencesKey("training_kcal")] = 2500
                prefs[stringPreferencesKey("training_days")] = "2,4"
                prefs[stringPreferencesKey("goal_mode")] = "BULK"
                prefs[doublePreferencesKey("goal_weekly_rate_kg")] = 0.2
            }
            val repo = DataStoreSettingsRepository(store)

            val legacy = repo.legacyTargets()
            assertThat(legacy.rest).isEqualTo(Targets(2100, 130, 260, 75))
            assertThat(legacy.trainingEnabled).isTrue()
            assertThat(legacy.training.kcal).isEqualTo(2500)
            assertThat(legacy.trainingDays).containsExactly(2, 4)
            assertThat(
                repo.settings
                    .first()
                    .plan.mode,
            ).isEqualTo(PlanMode.COLLABORATIVE)
            assertThat(
                repo.settings
                    .first()
                    .plan.goal,
            ).isEqualTo(PlanGoal(GoalDirection.GAIN, 0.25))
        }

    @Test
    fun `experience, body fat, auto macros and dismissed guardrails are written and read back`() =
        runTest {
            val repo = DataStoreSettingsRepository.create(folder.root.resolve("f.preferences_pb"))
            val plan =
                PlanSettings(
                    mode = PlanMode.COLLABORATIVE,
                    profile = BodyProfile(Sex.FEMALE, 1992, 165, ActivityLevel.MODERATE, TrainingExperience.ADVANCED, 24.5),
                    autoMacros = false,
                    intakeReviews = mapOf("2026-10-10" to dev.antomanc.kateki.core.model.IntakeReview.FAST),
                    dismissedGuardrails = mapOf("CUT_DURATION" to 22, "LOW_FAT" to 20),
                )

            repo.update { it.copy(plan = plan) }
            assertThat(repo.settings.first().plan).isEqualTo(plan)

            repo.update { it.copy(plan = plan.copy(profile = plan.profile.copy(experience = null, bodyFatPct = null))) }
            val cleared = repo.settings.first().plan
            assertThat(cleared.profile.experience).isNull()
            assertThat(cleared.profile.bodyFatPct).isNull()
            assertThat(cleared.dismissedGuardrails).isEqualTo(plan.dismissedGuardrails)
        }

    @Test
    fun `a plan saved before phases reads with the new fields at their defaults`() =
        runTest {
            val store = PreferenceDataStoreFactory.create(produceFile = { folder.root.resolve("g.preferences_pb") })
            store.edit { prefs ->
                prefs[stringPreferencesKey("plan_mode")] = "COLLABORATIVE"
                prefs[stringPreferencesKey("profile_sex")] = "MALE"
                prefs[intPreferencesKey("profile_height_cm")] = 180
            }

            val plan = DataStoreSettingsRepository(store).settings.first().plan

            assertThat(plan.mode).isEqualTo(PlanMode.COLLABORATIVE)
            assertThat(plan.profile).isEqualTo(BodyProfile(sex = Sex.MALE, heightCm = 180))
            assertThat(plan.autoMacros).isTrue()
            assertThat(plan.dismissedGuardrails).isEmpty()
        }

    @Test
    fun `a guardrail is dismissed at its severity, raised again, and all are cleared`() =
        runTest {
            val store = PreferenceDataStoreFactory.create(produceFile = { folder.root.resolve("h.preferences_pb") })
            val repo = DataStoreSettingsRepository(store)

            repo.dismissGuardrail(GuardrailKind.CUT_DURATION, 21)
            repo.dismissGuardrail(GuardrailKind.LOW_FAT, 20)
            repo.dismissGuardrail(GuardrailKind.CUT_DURATION, 22)
            assertThat(
                repo.settings
                    .first()
                    .plan.dismissedGuardrails,
            ).containsExactly("CUT_DURATION", 22, "LOW_FAT", 20)

            repo.clearDismissedGuardrails()
            assertThat(
                repo.settings
                    .first()
                    .plan.dismissedGuardrails,
            ).isEmpty()
            assertThat(store.data.first()[stringPreferencesKey("dismissed_guardrails")]).isNull()

            // A value this version cannot read shows every guardrail again rather than failing.
            store.edit { it[stringPreferencesKey("dismissed_guardrails")] = "[1, 2]" }
            assertThat(
                repo.settings
                    .first()
                    .plan.dismissedGuardrails,
            ).isEmpty()
        }

    @Test
    fun `diary display preferences are written and read back`() =
        runTest {
            val file = folder.root.resolve("diary-display.preferences_pb")
            val store = PreferenceDataStoreFactory.create(produceFile = { file })
            val repo = DataStoreSettingsRepository(store)
            val custom =
                DiaryDisplayPreferences(
                    hoursMode = TimelineHoursMode.ALL_HOURS,
                    density = TimelineDensity.FOLDED,
                    quickAddTelemetry = QuickAddTelemetryMode.MEAL_ONLY,
                )

            repo.update { it.copy(diaryDisplay = custom) }

            assertThat(DataStoreSettingsRepository(store).settings.first().diaryDisplay).isEqualTo(custom)
        }
}
