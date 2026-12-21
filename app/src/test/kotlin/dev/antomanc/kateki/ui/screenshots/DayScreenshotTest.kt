package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.data.backup.BackupSummary
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DiaryDisplayPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSittings
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.TargetProposal
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.diary.BarcodeScanState
import dev.antomanc.kateki.ui.diary.ComposerState
import dev.antomanc.kateki.ui.diary.DayActions
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.ExpandedItem
import dev.antomanc.kateki.ui.diary.ItemDestination
import dev.antomanc.kateki.ui.diary.MealPanel
import dev.antomanc.kateki.ui.diary.MealPlanTargetMode
import dev.antomanc.kateki.ui.diary.PlannerActions
import dev.antomanc.kateki.ui.diary.PlannerTargetField
import dev.antomanc.kateki.ui.diary.QuickLog
import dev.antomanc.kateki.ui.diary.SittingActions
import dev.antomanc.kateki.ui.diary.TimelineActions
import dev.antomanc.kateki.ui.diary.TransferActions
import dev.antomanc.kateki.ui.diary.TransferMode
import dev.antomanc.kateki.ui.plan.CheckInChoice
import dev.antomanc.kateki.ui.plan.NextPhaseChoice
import dev.antomanc.kateki.ui.plan.PhaseFlowActions
import dev.antomanc.kateki.ui.plan.PhaseSetupDraft
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.plan.TrainingChange
import dev.antomanc.kateki.ui.settings.AiSettingsActions
import dev.antomanc.kateki.ui.settings.AiSettingsState
import dev.antomanc.kateki.ui.settings.BackupActions
import dev.antomanc.kateki.ui.settings.BackupState
import dev.antomanc.kateki.ui.settings.KeyCheck
import dev.antomanc.kateki.ui.settings.SettingsActions
import dev.antomanc.kateki.ui.settings.SupplementDraft
import dev.antomanc.kateki.ui.shared.AppMessage
import dev.antomanc.kateki.ui.shared.Toast
import dev.antomanc.kateki.ui.shared.ToastAction
import dev.antomanc.kateki.ui.trend.TrendActions
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** Golden images of the day screen in both worlds. Record with `recordRoborazziDebug`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DayScreenshotTest : ScreenshotHarness() {
    @Test
    @Config(qualifiers = COMPACT)
    fun day360Washi() = capture("day_360", dark = false, state())

    @Test
    @Config(qualifiers = COMPACT)
    fun day360Sumi() = capture("day_360", dark = true, state())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun day720Washi() = capture("day_720", dark = false, state())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun day720Sumi() = capture("day_720", dark = true, state())

    @Test
    @Config(qualifiers = COMPACT)
    fun preloggedScale360Washi() = capture("weigh_360", dark = false, prelogged(), clickTag = "scale_open")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun preloggedScale720Sumi() = capture("weigh_720", dark = true, prelogged(), clickTag = "scale_open")

    private fun weighed() =
        state {
            val tofu = MealItem(23, "off_9", "Tofu", 100.0, Nutrients(135.0, 15.0, 3.0, 7.0), WeightState.AS_SERVED, NutritionSource.OFF)
            copy(draft = "125,5 g Tofu", products = persistentListOf(FoodMemory.fromProduct(tofu, 0)))
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun weighed360Washi() = capture("weighed_360", dark = false, weighed(), openComposer = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun weighed720Sumi() = capture("weighed_720", dark = true, weighed(), openComposer = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun weighedSearch360Sumi() {
        val tofu = MealItem(0, "core_tofu", "Tofu compatto", 125.0, Nutrients(135.0, 15.0, 3.0, 7.0), WeightState.RAW, NutritionSource.USDA)
        val rows = persistentListOf(tofu, tofu.copy(foodKey = "core_tofu_silken", name = "Tofu vellutato"))
        capture("local_search_360", dark = true, state { copy(draft = "125 g tofu", localResults = rows) }, openComposer = true)
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun offlineFirstMeal360Washi() {
        val first = state(emptyList()) { copy(settings = settings.copy(ai = null, onboardingDone = true)) }
        capture("first_local_360", dark = false, first)
    }

    private fun prelogged() = state(listOf(pasta, demo.last())) { copy(date = today.plusDays(1)) }

    @Test
    @Config(qualifiers = COMPACT)
    fun prelogged360Washi() = capture("prelogged_360", dark = false, prelogged())

    @Test
    @Config(qualifiers = COMPACT)
    fun prelogged360Sumi() = capture("prelogged_360", dark = true, prelogged())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun prelogged720Washi() = capture("prelogged_720", dark = false, prelogged())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun prelogged720Sumi() = capture("prelogged_720", dark = true, prelogged())

    private fun groupedState(
        overlay: DayOverlay = DayOverlay.None(),
        withDockTarget: Boolean = true,
    ) = state {
        val crackers =
            Meal(
                id = 910,
                time = LocalTime.of(13, 15),
                title = "Crackers integrali",
                state =
                    MealState.Ready(
                        listOf(
                            MealItem(
                                911,
                                "off_crackers",
                                "Crackers integrali",
                                30.0,
                                Nutrients(400.0, 11.0, 66.0, 10.0),
                                WeightState.AS_SERVED,
                                NutritionSource.OFF,
                            ),
                        ),
                    ),
                groupId = "lunch",
            )
        val apple =
            Meal(
                id = 920,
                time = LocalTime.of(13, 35),
                title = "Mela",
                state =
                    MealState.Ready(
                        listOf(
                            MealItem(
                                921,
                                "crea_apple",
                                "Mela con buccia",
                                150.0,
                                Nutrients(53.0, 0.3, 13.8, 0.2),
                                WeightState.RAW,
                                NutritionSource.CREA,
                            ),
                        ),
                    ),
                groupId = "lunch",
            )
        val grouped =
            listOf(
                demo[0],
                crackers,
                pasta.copy(groupId = "lunch"),
                apple,
                demo[3],
            )
        val sittings = MealSittings.group(grouped)
        val lunchSitting = sittings.first { it.groupId == "lunch" }
        copy(
            meals = grouped.toImmutableList(),
            summary = NutritionCalculator.summary(grouped, summary.targets),
            overlay = overlay,
            dockTargetSitting = if (withDockTarget) lunchSitting else null,
        )
    }

    @Test
    @Config(qualifiers = COMPACT)
    fun dayGrouped360Washi() = capture("day_grouped_360", dark = false, groupedState(), timelineKey = "free_12")

    @Test
    @Config(qualifiers = COMPACT)
    fun afterAddingToGroup360Sumi() =
        capture("day_grouped_added_360", dark = true, groupedState(DayOverlay.None(selectedMealId = 910)), timelineKey = "free_12")

    @Test
    @Config(qualifiers = COMPACT)
    fun dayGrouped360Sumi() = capture("day_grouped_360", dark = true, groupedState(), timelineKey = "free_12")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun dayGrouped720Washi() = capture("day_grouped_720", dark = false, groupedState(), timelineKey = "free_12")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun dayGrouped720Sumi() = capture("day_grouped_720", dark = true, groupedState(), timelineKey = "free_12")

    @Test
    @Config(qualifiers = COMPACT)
    fun sittingSheet360Washi() =
        capture(
            "sitting_sheet_360",
            dark = false,
            groupedState(DayOverlay.MealDetail("g:lunch", pasta.id), withDockTarget = false),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun sittingSheet360Sumi() =
        capture(
            "sitting_sheet_360",
            dark = true,
            groupedState(DayOverlay.MealDetail("g:lunch", pasta.id), withDockTarget = false),
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun sittingSheet720Washi() =
        capture(
            "sitting_sheet_720",
            dark = false,
            groupedState(DayOverlay.MealDetail("g:lunch", pasta.id), withDockTarget = false),
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun sittingSheet720Sumi() =
        capture(
            "sitting_sheet_720",
            dark = true,
            groupedState(DayOverlay.MealDetail("g:lunch", pasta.id), withDockTarget = false),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSheetWashi() = capture("meal_sheet_ruler_360", dark = false, sheetState())

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSheetSumi() = capture("meal_sheet_ruler_360", dark = true, sheetState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun mealSheet720Washi() = capture("meal_sheet_ruler_720", dark = false, sheetState())

    private fun splitState() = state { copy(overlay = DayOverlay.MealDetail(pasta.id, activePanel = MealPanel.Splitting)) }

    private fun nutrientsState() = state { copy(overlay = DayOverlay.MealDetail(pasta.id, activePanel = MealPanel.Nutrients)) }

    @Test
    @Config(qualifiers = COMPACT)
    fun mealNutrientsWashi() = capture("meal_nutrients_360", dark = false, nutrientsState())

    @Test
    @Config(qualifiers = COMPACT)
    fun mealNutrientsSumi() = capture("meal_nutrients_360", dark = true, nutrientsState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun mealNutrients720Washi() = capture("meal_nutrients_720", dark = false, nutrientsState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun mealNutrients720Sumi() = capture("meal_nutrients_720", dark = true, nutrientsState())

    @Test
    @Config(qualifiers = COMPACT)
    fun pendingWashi() = capture("pending_360", dark = false, pendingState(), timelineKey = "free_15")

    @Test
    @Config(qualifiers = COMPACT)
    fun pendingSumi() = capture("pending_360", dark = true, pendingState(), timelineKey = "free_15")

    @Test
    @Config(qualifiers = COMPACT)
    fun queuedAndFailedWashi() = capture("queued_failed_360", dark = false, troubleState(), timelineKey = "free_16")

    @Test
    @Config(qualifiers = COMPACT)
    fun queuedAndFailedSumi() = capture("queued_failed_360", dark = true, troubleState(), timelineKey = "free_16")

    private fun toastState(undo: Boolean) =
        state {
            val message = if (undo) AppMessage.ItemRemoved("Olio EVO") else AppMessage.ClarificationAnswered("Avena")
            copy(toast = Toast(id = 1, message = message, action = if (undo) ToastAction.UNDO else null))
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun toastUndoWashi() = capture("toast_undo_360", dark = false, toastState(undo = true))

    @Test
    @Config(qualifiers = COMPACT)
    fun sheetToastWashi() =
        capture(
            "toast_sheet_360",
            dark = false,
            sheetState().copy(toast = Toast(id = 1, message = AppMessage.TimeUpdated(LocalTime.of(13, 30)))),
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun sheetToast720Washi() =
        capture(
            "toast_sheet_720",
            dark = false,
            sheetState().copy(toast = Toast(id = 1, message = AppMessage.TimeUpdated(LocalTime.of(13, 30)))),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun tomorrowEmptyWashi() =
        capture(
            "day_tomorrow_360",
            dark = false,
            state().copy(
                date = state().today.plusDays(1),
                meals = persistentListOf(),
                summary = NutritionCalculator.summary(emptyList(), state().summary.targets),
                hasPreviousDayMeals = true,
            ),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun tomorrowEmptySumi() =
        capture(
            "day_tomorrow_360",
            dark = true,
            state().copy(
                date = state().today.plusDays(1),
                meals = persistentListOf(),
                summary = NutritionCalculator.summary(emptyList(), state().summary.targets),
                hasPreviousDayMeals = true,
            ),
        )

    private val quickAddEmpty = state { copy(overlay = DayOverlay.QuickAdd(LocalTime.of(20, 0))) }

    @Test
    @Config(qualifiers = COMPACT)
    fun composerWashi() = capture("composer_360", dark = false, quickAddEmpty, openComposer = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun composerSumi() = capture("composer_360", dark = true, quickAddEmpty, openComposer = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun toastSumi() = capture("toast_360", dark = true, toastState(undo = false))

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsWashi() = capture("settings_360", dark = false, state(), tab = KatekiTab.SETTINGS)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSumi() = capture("settings_360", dark = true, state(), tab = KatekiTab.SETTINGS)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settings720Washi() = capture("settings_720", dark = false, state(), tab = KatekiTab.SETTINGS)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settings720Sumi() = capture("settings_720", dark = true, state(), tab = KatekiTab.SETTINGS)

    private val photoDraft =
        state {
            copy(
                draftPhoto = "demo:pesto",
                draft = "piatto fondo, un filo d'olio",
                overlay = DayOverlay.QuickAdd(LocalTime.of(13, 0)),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun photoDraftWashi() = capture("photo_draft_360", dark = false, photoDraft)

    @Test
    @Config(qualifiers = COMPACT)
    fun photoDraftSumi() = capture("photo_draft_360", dark = true, photoDraft)

    private val listening =
        state {
            copy(
                composer = ComposerState.Dictating(baseText = ""),
                draft = "tofu affumicato con zucchine",
                overlay = DayOverlay.QuickAdd(LocalTime.of(13, 0)),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun listeningWashi() = capture("listening_360", dark = false, listening)

    @Test
    @Config(qualifiers = COMPACT)
    fun listeningSumi() = capture("listening_360", dark = true, listening)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsHealthWashi() = healthSettings("360", false)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsHealthSumi() = healthSettings("360", true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsHealth720Washi() = healthSettings("720", false)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsHealth720Sumi() = healthSettings("720", true)

    private fun healthSettings(width: String, dark: Boolean) =
        capture(
            "settings_health_$width",
            dark = dark,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_sync",
            scrollTo = "Peso (letto e scritto)",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSplitWashi() = capture("meal_split_360", dark = false, splitState(), scrollTo = "Dividi e salva")

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSplitSumi() = capture("meal_split_360", dark = true, splitState(), scrollTo = "Dividi e salva")

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsBackupWashi() =
        capture(
            "settings_backup_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_data",
            scrollTo = "Backup salvato: 124 pasti.",
            backup = BackupState.Exported(BackupSummary(meals = 124, presets = 6, photos = 31)),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsBackupSumi() =
        capture(
            "settings_backup_360",
            dark = true,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_data",
            scrollTo = "Questo file non è un backup di Kateki, o viene da una versione più recente.",
            backup = BackupState.Failed(restoring = true, notABackup = true),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsOtherAppsWashi() =
        capture(
            "settings_other_apps_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_data",
            scrollTo = "Tameki",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsOtherAppsSumi() =
        capture(
            "settings_other_apps_360",
            dark = true,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_data",
            scrollTo = "Tameki",
        )

    /** Claude with a saved key that checked out; the half-typed model is completed from the list. */
    private val claudeReady =
        AiSettingsState(
            provider = AiProvider.ANTHROPIC,
            model = "claude-s",
            baseUrl = AiProvider.ANTHROPIC.defaultBaseUrl.orEmpty(),
            hasKey = true,
            check = KeyCheck.Valid(persistentListOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-sonnet-5", "claude-haiku-5-5")),
            isLoaded = true,
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiWashi() =
        capture(
            "settings_ai_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            ai = claudeReady,
            openHubTag = "settings_hub_ai",
            clickTag = "ai_summary",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiSumi() =
        capture(
            "settings_ai_360",
            dark = true,
            state(),
            tab = KatekiTab.SETTINGS,
            ai = claudeReady,
            openHubTag = "settings_hub_ai",
            clickTag = "ai_summary",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiSummaryWashi() =
        capture(
            "settings_ai_summary_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            ai = claudeReady,
            openHubTag = "settings_hub_ai",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiCustomWashi() =
        capture(
            "settings_ai_custom_360",
            dark = false,
            state(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_ai",
            ai =
                AiSettingsState(
                    provider = AiProvider.CUSTOM,
                    model = "qwen3-vl",
                    baseUrl = "http://192.168.1.20:8080/v1",
                    check = KeyCheck.Failed(EstimationErrorReason.OFFLINE),
                    isLoaded = true,
                ),
        )

    private val onboardingDay = state(emptyList()) { copy(settings = settings.copy(onboardingDone = false, ai = null)) }

    /** The setup before anything is filled in, then with a body and a goal. */
    private val onboardingBlank = PlanUiState(today, settings = PlanSettings(), onboardingDone = false, isLoaded = true)

    private val onboardingFilled by lazy { demoPlan.copy(onboardingDone = false) }

    @Test
    @Config(qualifiers = COMPACT)
    fun imperialProfile() =
        capture(
            "onboarding_imperial_360",
            dark = false,
            onboardingDay.copy(settings = onboardingDay.settings.copy(units = MeasurementUnits.forRegion("US"))),
            plan = onboardingFilled,
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingWashi() = capture("onboarding_360", dark = false, onboardingDay, plan = onboardingBlank)

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingSumi() = capture("onboarding_360", dark = true, onboardingDay, plan = onboardingBlank)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun onboarding720Washi() = capture("onboarding_720", dark = false, onboardingDay, plan = onboardingFilled)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun onboarding720Sumi() = capture("onboarding_720", dark = true, onboardingDay, plan = onboardingFilled)

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingGoalWashi() =
        capture(
            "onboarding_goal_360",
            dark = false,
            onboardingDay,
            plan = onboardingFilled,
            clickTag = "onboarding_skip",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingGoalSumi() =
        capture(
            "onboarding_goal_360",
            dark = true,
            onboardingDay,
            plan = onboardingFilled,
            clickTag = "onboarding_skip",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingResultWashi() = onboardingResult(dark = false)

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingResultSumi() = onboardingResult(dark = true)

    private fun onboardingResult(dark: Boolean) =
        capture("onboarding_result_360", dark, onboardingDay, plan = onboardingFilled, clickTag = "onboarding_skip", clickTimes = 3)

    private val trainingBudget =
        demoBudget.copy(
            training = TrainingSplit(enabled = true, days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
        )

    private val trainingPlan by lazy { plan(trainingBudget) }

    private val trainingDay =
        state {
            copy(dayKind = DayKind.TRAINING, summary = NutritionCalculator.summary(demo, trainingBudget.targetsFor(DayKind.TRAINING)))
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun dayTraining360Washi() = capture("day_training_360", dark = false, trainingDay, plan = trainingPlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun dayTraining360Sumi() = capture("day_training_360", dark = true, trainingDay, plan = trainingPlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun plan360Washi() = capture("plan_360", dark = false, state(), clickTag = "hero_target")

    @Test
    @Config(qualifiers = COMPACT)
    fun plan360Sumi() = capture("plan_360", dark = true, state(), clickTag = "hero_target")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun plan720Washi() = capture("plan_720", dark = false, state(), clickTag = "hero_target")

    @Test
    @Config(qualifiers = UNFOLDED)
    fun plan720Sumi() = capture("plan_720", dark = true, state(), clickTag = "hero_target")

    @Test
    @Config(qualifiers = COMPACT)
    fun planTrainingWashi() =
        capture(
            "plan_training_360",
            dark = false,
            trainingDay,
            plan = trainingPlan,
            clickTag = "hero_target",
            scrollTo = "Giorno del check-in",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun planTrainingSumi() =
        capture(
            "plan_training_360",
            dark = true,
            trainingDay,
            plan = trainingPlan,
            clickTag = "hero_target",
            scrollTo = "Giorno del check-in",
        )

    private val manualPlan get() = demoPlan.copy(settings = demoPlan.settings.copy(mode = PlanMode.MANUAL), checkIn = CheckInStatus.Off)

    @Test
    @Config(qualifiers = COMPACT)
    fun planManualWashi() = capture("plan_manual_360", dark = false, state(), plan = manualPlan, clickTag = "hero_target")

    private val duePlan get() =
        demoPlan.copy(
            checkIn =
                CheckInStatus.Due(
                    TargetProposal(Targets(2140, 140, 241, 72), deltaKcal = -160, estimatedTdee = 2480),
                    goalReached = false,
                ),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun dayCheckInWashi() = capture("day_check_in_360", dark = false, state(), plan = duePlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun dayCheckInSumi() = capture("day_check_in_360", dark = true, state(), plan = duePlan)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun dayCheckIn720Washi() = capture("day_check_in_720", dark = false, state(), plan = duePlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun trendCheckInWashi() = capture("trend_check_in_360", dark = false, state(), tab = KatekiTab.TREND, trend = trend, plan = duePlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun trendCheckInSumi() = capture("trend_check_in_360", dark = true, state(), tab = KatekiTab.TREND, trend = trend, plan = duePlan)

    @Test
    @Config(qualifiers = COMPACT)
    fun trend360Washi() = capture("trend_360", dark = false, state(), tab = KatekiTab.TREND, trend = trend)

    @Test
    @Config(qualifiers = COMPACT)
    fun trend360Sumi() = capture("trend_360", dark = true, state(), tab = KatekiTab.TREND, trend = trend)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trend720Washi() = capture("trend_720", dark = false, state(), tab = KatekiTab.TREND, trend = trend)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trend720Sumi() = capture("trend_720", dark = true, state(), tab = KatekiTab.TREND, trend = trend)

    @Test
    @Config(qualifiers = COMPACT)
    fun trendScrubWashi() = capture("trend_scrub_360", dark = false, state(), tab = KatekiTab.TREND, trend = trend, scrubChart = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun trendScrubSumi() = capture("trend_scrub_360", dark = true, state(), tab = KatekiTab.TREND, trend = trend, scrubChart = true)
}

internal object NoBackupActions : BackupActions {
    override fun suggestedName() = "kateki-backup.zip"

    override fun onExport(uri: String) = Unit

    override fun onRequestRestore() = Unit

    override fun onCancelRestore() = Unit

    override fun onRestore(uri: String) = Unit
}

internal object NoAiActions : AiSettingsActions {
    override fun onProviderSelect(provider: AiProvider) = Unit

    override fun onApiKeySave(key: String) = Unit

    override fun onApiKeyClear() = Unit

    override fun onModelChange(model: String) = Unit

    override fun onFastModelChange(model: String) = Unit

    override fun onBaseUrlChange(baseUrl: String) = Unit

    override fun onCheck() = Unit
}

internal object NoSittingActions : SittingActions {
    override fun onSittingClick(sittingKey: String) = Unit

    override fun onAddToSitting(sittingKey: String) = Unit

    override fun onDetachDockTarget() = Unit

    override fun onDetachMeal(mealId: Long) = Unit

    override fun onJoinPreviousSitting(mealId: Long) = Unit
}

internal object NoTransferActions : TransferActions {
    override fun onOpenForOpen() = Unit

    override fun onOpenForMeal(mealId: Long) = Unit

    override fun onOpenForMeals(mealIds: Set<Long>) = Unit

    override fun onOpenForItem(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onBack() = Unit

    override fun onModeChange(mode: TransferMode) = Unit

    override fun onToggleDate(date: LocalDate) = Unit

    override fun onPreviousWeek() = Unit

    override fun onNextWeek() = Unit

    override fun onTimeChange(time: LocalTime) = Unit

    override fun onSelectItemDestination(destination: ItemDestination) = Unit

    override fun onConfirm() = Unit
}

internal object NoTimelineActions : TimelineActions {
    override fun onOpenQuickAdd(
        targetTime: LocalTime,
        focusInput: Boolean,
        anchorId: Long?,
    ) = Unit

    override fun onQuickAddTimeChange(targetTime: LocalTime) = Unit

    override fun onQuickAddStateFilter(state: dev.antomanc.kateki.core.model.WeightState?) = Unit

    override fun onCycleQuickAddTelemetry() = Unit

    override fun onQuickAddStageItem(item: MealItem) = Unit

    override fun onQuickAddStageItems(items: List<MealItem>) = Unit

    override suspend fun plateAlternatives(text: String) = emptyList<MealItem>()

    override fun onReplacePlateItem(entryId: Long, item: MealItem) = Unit

    override fun onPreferFood(query: String, key: String?) = Unit

    override fun onPlateAnswer(estimateId: Long, option: Int) = Unit

    override fun onPlateGrams(entryId: Long, grams: Double) = Unit

    override fun onQuickAddRemoveStaged(entryId: Long) = Unit

    override fun onQuickAddClearPlate() = Unit

    override fun onQuickAddCommitPlate() = Unit

    override fun onStartInlineGramEdit(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onInlineGramChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    ) = Unit

    override fun onCommitInlineGramEdit(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onCancelInlineGramEdit() = Unit

    override fun onToggleSelectItem(mealId: Long, itemId: Long) = Unit

    override fun onToggleSelectMeal(mealId: Long) = Unit

    override fun onToggleSelectHour(hour: Int) = Unit

    override fun onToggleSelectAll() = Unit

    override fun onClearSelection() = Unit

    override fun onToggleQuickMoveHour(open: Boolean) = Unit

    override fun onBulkMoveTime(targetTime: LocalTime) = Unit

    override fun onBulkOpenTransfer() = Unit

    override fun onBulkSaveAsPreset() = Unit

    override fun onBulkDeleteSelected() = Unit

    override fun onOpenFoodEditor(
        mealId: Long,
        itemId: Long,
        focusQuantity: Boolean,
    ) = Unit

    override fun onOpenQuickAddFoodEditor(
        item: MealItem,
        plateEntryId: Long?,
    ) = Unit

    override fun onCommitFoodEditor(
        grams: Double,
        time: LocalTime?,
    ) = Unit

    override fun onSetFoodIconOverride(
        foodKey: String,
        iconId: String?,
    ) = Unit
}

internal object NoActions : DayActions {
    override val planner: PlannerActions = NoPlannerActions
    override val sittings: SittingActions = NoSittingActions
    override val transfer: TransferActions = NoTransferActions
    override val timeline: TimelineActions = NoTimelineActions

    override fun onDraftChange(text: String) = Unit

    override fun onSplitMeal(share: Double) = Unit

    override fun onStartSplit(mealId: Long) = Unit

    override fun onUpdateTime(time: LocalTime) = Unit

    override fun onSubmit() = Unit

    override fun onQueueEstimate() = Unit

    override fun onRefinePlate(estimateId: Long, instruction: String) = Unit

    override fun onCancelEstimate() = Unit

    override fun onLogLocal(text: String, item: MealItem) = Unit

    override fun onDictate() = Unit

    override fun onDictationDenied() = Unit

    override fun onOpenCamera() = Unit

    override fun onBarcode(code: String) = Unit

    override fun onScanLabel() = Unit

    override fun onKeepScanning() = Unit

    override fun onLabelPhotoTaken(
        uri: String,
        label: BarcodeScanState.ScanningLabel,
    ) = Unit

    override fun onPhotoTaken(uri: String) = Unit

    override fun onPhotoFailed() = Unit

    override fun onRemovePhoto() = Unit

    override fun onCameraDenied() = Unit

    override fun onMealClick(mealId: Long, itemId: Long?) = Unit

    override fun onDismissSheet() = Unit

    override fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    ) = Unit

    override fun onItemClick(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onItemEditExactGrams(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onGramsChange(
        mealId: Long,
        itemId: Long,
        grams: Double?,
    ) = Unit

    override fun onGramsSettle(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onRemoveItem(
        mealId: Long,
        itemId: Long,
    ) = Unit

    override fun onDeleteMeal(mealId: Long) = Unit

    override fun onDeleteOpen() = Unit

    override fun onToastAction(toastId: Long) = Unit

    override fun onSaveAsPreset() = Unit

    override fun onStartRefine(mealId: Long?) = Unit

    override fun onRefine(instruction: String) = Unit

    override fun onToggleEntryMenu(mealId: Long) = Unit

    override fun onQuickAdd(presetId: Long) = Unit

    override fun onDeletePreset(presetId: Long) = Unit

    override fun onOpenMacroCloser() = Unit

    override fun onMacroCloserFocusChange(focus: MacroFocus) = Unit

    override fun onLogCloserSuggestion(index: Int) = Unit

    override fun onPreviousDay() = Unit

    override fun onNextDay() = Unit

    override fun onOpenDiaryDate(date: LocalDate) = Unit

    override fun onJumpToToday() = Unit

    override fun onCopyPreviousDay() = Unit

    override fun onToggleDayKind() = Unit

    override fun onToastTimeout(toastId: Long) = Unit

    override fun onQuickLog(request: QuickLog) = Unit

    override fun onQuickLogHandled() = Unit

    override fun onShown() = Unit

    override fun onTogglePanel(panel: MealPanel) = Unit
}

internal object NoPlannerActions : PlannerActions {
    override fun onOpenMealPlanner() = Unit

    override fun onPlannerTargetModeChange(mode: MealPlanTargetMode) = Unit

    override fun onPlannerCustomFieldChange(
        field: PlannerTargetField,
        value: String,
    ) = Unit

    override fun onPlannerInstructionChange(text: String) = Unit

    override fun onPlannerDictate() = Unit

    override fun onPlannerOpenCamera() = Unit

    override fun onPlannerRemovePhoto() = Unit

    override fun onPlannerRemoveScannedProduct(barcode: String) = Unit

    override fun onPlannerToggleScannedPin(barcode: String) = Unit

    override fun onPlannerSubmit() = Unit

    override fun onPlannerRecalculate() = Unit

    override fun onPlannerFit(preview: dev.antomanc.kateki.core.model.MealPlanProposal) = Unit

    override fun onPlannerItemClick(itemId: Long) = Unit

    override fun onPlannerGramsChange(
        itemId: Long,
        grams: Double?,
    ) = Unit

    override fun onPlannerGramsSettle(itemId: Long) = Unit

    override fun onPlannerTogglePin(itemId: Long) = Unit

    override fun onPlannerRemoveItem(itemId: Long) = Unit

    override fun onPlannerToggleNutrients() = Unit

    override fun onPlannerSaveAsPreset() = Unit

    override fun onPlannerLogMeal() = Unit

    override fun onPlannerReset() = Unit
}

internal object NoSettingsActions : SettingsActions {
    override fun onUnitsChange(units: MeasurementUnits) = Unit

    override fun onThemeChange(theme: ThemePreference) = Unit

    override fun onDiaryDisplayChange(display: DiaryDisplayPreferences) = Unit

    override fun onDietProfileChange(profile: DietaryProfile) = Unit

    override fun onDietNotesChange(notes: String) = Unit

    override fun onHealthConnectChange(enabled: Boolean) = Unit

    override fun onHealthStepsChange(enabled: Boolean) = Unit

    override fun onHealthWeightChange(enabled: Boolean) = Unit

    override fun onAppFunctionsChange(enabled: Boolean) = Unit

    override fun onSaveSupplement(draft: SupplementDraft) = Unit

    override fun onDeleteSupplement(id: Long) = Unit

    override fun onRenamePreset(
        presetId: Long,
        name: String,
    ) = Unit

    override fun onDeletePreset(presetId: Long) = Unit

    override fun onDeleteMemory(canonicalKey: String) = Unit

    override fun onToastAction(toastId: Long) = Unit

    override fun onToastTimeout(toastId: Long) = Unit
}

internal object NoTrendActions : TrendActions {
    override fun onShown() = Unit

    override fun onLogWeight(weightKg: Double) = Unit

    override fun onReview(date: java.time.LocalDate, review: IntakeReview?) = Unit

    override fun onCopyForCoach() = Unit

    override fun onToastTimeout(toastId: Long) = Unit
}

internal object NoPhaseFlowActions : PhaseFlowActions {
    override fun onOpenPhaseSetup() = Unit

    override fun onPickStrategy(strategy: PhaseStrategy) = Unit

    override fun onDraftChange(draft: PhaseSetupDraft) = Unit

    override fun onSetupNext() = Unit

    override fun onSelectWeek(week: Int) = Unit

    override fun onStartPhase(startDate: LocalDate) = Unit

    override fun onOpenCheckIn() = Unit

    override fun onBiofeedbackChange(biofeedback: Biofeedback) = Unit

    override fun onCheckInNext() = Unit

    override fun onSkipSignals() = Unit

    override fun onCheckInChoice(choice: CheckInChoice) = Unit

    override fun onConfirmCheckIn() = Unit

    override fun onKeepProposal() = Unit

    override fun onOpenDietBreak() = Unit

    override fun onDietBreakWeeksChange(weeks: Int) = Unit

    override fun onStartDietBreak() = Unit

    override fun onExtendDietBreak() = Unit

    override fun onEndDietBreak() = Unit

    override fun onMilestoneNext() = Unit

    override fun onNextPhaseChoice(choice: NextPhaseChoice) = Unit

    override fun onFinishMilestone() = Unit

    override fun onOpenGuardrail(guardrail: Guardrail) = Unit

    override fun onGuardrailAction(guardrail: Guardrail) = Unit

    override fun onDismissGuardrail(guardrail: Guardrail) = Unit

    override fun onMaintenanceChange(
        anchorKg: Double,
        bandPct: Double,
    ) = Unit

    override fun onFlowBack() = Unit

    override fun onCloseFlow() = Unit
}

internal object NoPlanActions : PlanActions {
    override val phases: PhaseFlowActions = NoPhaseFlowActions

    override fun onShown() = Unit

    override fun onModeChange(mode: PlanMode) = Unit

    override fun onProfileChange(profile: BodyProfile) = Unit

    override fun onWeightChange(weightKg: Double) = Unit

    override fun onGoalChange(goal: PlanGoal) = Unit

    override fun onProteinPerKgChange(perKg: Double) = Unit

    override fun onMacroStyleChange(style: dev.antomanc.kateki.core.model.MacroStyle) = Unit

    override fun onRestoreAutoMacros() = Unit

    override fun onManualKcalChange(kcal: Int) = Unit

    override fun onManualProteinChange(grams: Int) = Unit

    override fun onManualFatChange(grams: Int) = Unit

    override fun onTrainingChange(change: TrainingChange) = Unit

    override fun onCheckInDayChange(day: DayOfWeek) = Unit

    override fun onApplyCheckIn() = Unit

    override fun onKeepCheckIn() = Unit

    override fun onOnboardingPhaseChange(draft: PhaseSetupDraft?) = Unit

    override fun onFinishOnboarding() = Unit

    override fun onToastTimeout(toastId: Long) = Unit
}
