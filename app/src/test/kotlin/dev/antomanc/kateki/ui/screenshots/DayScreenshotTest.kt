package dev.antomanc.kateki.ui.screenshots

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.fake.DemoDay
import dev.antomanc.kateki.core.data.backup.BackupSummary
import dev.antomanc.kateki.core.model.AdaptiveSettings
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DayIntake
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.TargetProposal
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.day.AiSection
import dev.antomanc.kateki.ui.day.AiSettingsActions
import dev.antomanc.kateki.ui.day.AiSettingsState
import dev.antomanc.kateki.ui.day.BackupActions
import dev.antomanc.kateki.ui.day.BackupSection
import dev.antomanc.kateki.ui.day.BackupState
import dev.antomanc.kateki.ui.day.DayActions
import dev.antomanc.kateki.ui.day.DayMessage
import dev.antomanc.kateki.ui.day.DayScreen
import dev.antomanc.kateki.ui.day.DaySheet
import dev.antomanc.kateki.ui.day.DayUiState
import dev.antomanc.kateki.ui.day.KeyCheck
import dev.antomanc.kateki.ui.day.QuickLog
import dev.antomanc.kateki.ui.day.SettingsSlots
import dev.antomanc.kateki.ui.day.Toast
import dev.antomanc.kateki.ui.day.ToastAction
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** Golden images of the day screen in both worlds. Record with `recordRoborazziDebug`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DayScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 4)
    private val settings = UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN), Targets.DEFAULT)
    private val ids = SequentialIds()
    private val demo = DemoDay.meals(Language.IT, ids)
    private val presets = DemoDay.presets(Language.IT, ids)

    private fun state(
        meals: List<Meal> = demo,
        build: DayUiState.() -> DayUiState = { this },
    ) = DayUiState(
        date = today,
        today = today,
        meals = meals.toImmutableList(),
        summary = NutritionCalculator.summary(meals, settings.targets),
        presets = presets.toImmutableList(),
        settings = settings,
    ).build()

    private fun capture(
        name: String,
        dark: Boolean,
        state: DayUiState,
        openComposer: Boolean = false,
        ai: AiSettingsState = AiSettingsState(),
        scrollTo: String? = null,
        backup: BackupState = BackupState.Idle,
        click: String? = null,
    ) {
        val themed = state.copy(settings = state.settings.copy(theme = if (dark) ThemePreference.SUMI else ThemePreference.WASHI))
        compose.setContent {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                KatekiTheme(dark = dark) { DayScreen(themed, NoActions, settingsSlots = slots(ai, backup), camera = {}) }
            }
        }
        if (openComposer) compose.onNode(hasSetTextAction()).performClick()
        click?.let { compose.onNodeWithText(it).performClick() }
        scrollTo?.let { compose.onNodeWithText(it).performScrollTo() }
        compose.onRoot().captureRoboImage("src/test/screenshots/${name}_${if (dark) "sumi" else "washi"}.png")
    }

    private fun slots(
        ai: AiSettingsState,
        backup: BackupState,
    ) = SettingsSlots(ai = { AiSection(ai, NoAiActions) }, backup = { BackupSection(backup, NoBackupActions) })

    private val pasta get() = demo[2]

    private fun sheetState() =
        state {
            copy(selectedMealId = pasta.id, sheet = DaySheet.MealDetail(pasta.id), expandedItemId = pasta.items.first().id)
        }

    private fun pendingState() =
        state(
            demo +
                Meal(
                    ids.next(),
                    LocalTime.of(17, 5),
                    "tofu e zucchine",
                    emptyList(),
                    MealStatus.PENDING,
                    input = MealInput("tofu e zucchine"),
                ),
        )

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
    fun mealSheetWashi() = capture("meal_sheet_ruler_360", dark = false, sheetState())

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSheetSumi() = capture("meal_sheet_ruler_360", dark = true, sheetState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun mealSheet720Washi() = capture("meal_sheet_ruler_720", dark = false, sheetState())

    @Test
    @Config(qualifiers = COMPACT)
    fun pendingWashi() = capture("pending_360", dark = false, pendingState())

    @Test
    @Config(qualifiers = COMPACT)
    fun pendingSumi() = capture("pending_360", dark = true, pendingState())

    private fun toastState(undo: Boolean) =
        state {
            val message = if (undo) DayMessage.ItemRemoved("Olio EVO") else DayMessage.ClarificationAnswered("Avena")
            copy(toast = Toast(id = 1, message = message, action = if (undo) ToastAction.UNDO else null))
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun toastUndoWashi() = capture("toast_undo_360", dark = false, toastState(undo = true))

    @Test
    @Config(qualifiers = COMPACT)
    fun gramsToastWashi() =
        capture(
            "toast_grams_sheet_360",
            dark = false,
            sheetState().copy(toast = Toast(id = 1, message = DayMessage.GramsRemembered(200, pasta.items.first().name))),
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun gramsToast720Washi() =
        capture(
            "toast_grams_sheet_720",
            dark = false,
            sheetState().copy(toast = Toast(id = 1, message = DayMessage.GramsRemembered(200, pasta.items.first().name))),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun composerWashi() = capture("composer_360", dark = false, state(), openComposer = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun composerSumi() = capture("composer_360", dark = true, state(), openComposer = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun toastSumi() = capture("toast_360", dark = true, toastState(undo = false))

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsWashi() = capture("settings_360", dark = false, state { copy(sheet = DaySheet.Settings) })

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSumi() = capture("settings_360", dark = true, state { copy(sheet = DaySheet.Settings) })

    private val photoDraft = state { copy(draftPhoto = "demo:pesto", draft = "piatto fondo, un filo d'olio") }

    @Test
    @Config(qualifiers = COMPACT)
    fun photoDraftWashi() = capture("photo_draft_360", dark = false, photoDraft)

    @Test
    @Config(qualifiers = COMPACT)
    fun photoDraftSumi() = capture("photo_draft_360", dark = true, photoDraft)

    private val listening = state { copy(isDictating = true, draft = "tofu affumicato con zucchine") }

    @Test
    @Config(qualifiers = COMPACT)
    fun listeningWashi() = capture("listening_360", dark = false, listening)

    @Test
    @Config(qualifiers = COMPACT)
    fun listeningSumi() = capture("listening_360", dark = true, listening)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsHealthWashi() =
        capture("settings_health_360", dark = false, state { copy(sheet = DaySheet.Settings) }, scrollTo = "Spento")

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSplitWashi() = capture("meal_split_360", dark = false, sheetState(), click = "Porzioni", scrollTo = "Dividi e salva")

    @Test
    @Config(qualifiers = COMPACT)
    fun mealSplitSumi() = capture("meal_split_360", dark = true, sheetState(), click = "Porzioni", scrollTo = "Dividi e salva")

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsBackupWashi() =
        capture(
            "settings_backup_360",
            dark = false,
            state { copy(sheet = DaySheet.Settings) },
            scrollTo = "Backup salvato: 124 pasti.",
            backup = BackupState.Exported(BackupSummary(meals = 124, presets = 6, photos = 31)),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsBackupSumi() =
        capture(
            "settings_backup_360",
            dark = true,
            state { copy(sheet = DaySheet.Settings) },
            scrollTo = "Questo file non è un backup di Kateki, o viene da una versione più recente.",
            backup = BackupState.Failed(restoring = true, notABackup = true),
        )

    /** Claude with a saved key that checked out; the half-typed model is completed from the list. */
    private val claudeReady =
        AiSettingsState(
            provider = AiProvider.ANTHROPIC,
            model = "claude-s",
            baseUrl = AiProvider.ANTHROPIC.defaultBaseUrl.orEmpty(),
            hasKey = true,
            check = KeyCheck.Valid(persistentListOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-sonnet-5", "claude-haiku-5-5")),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiWashi() = capture("settings_ai_360", dark = false, state { copy(sheet = DaySheet.Settings) }, ai = claudeReady)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiSumi() = capture("settings_ai_360", dark = true, state { copy(sheet = DaySheet.Settings) }, ai = claudeReady)

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsAiCustomWashi() =
        capture(
            "settings_ai_custom_360",
            dark = false,
            state { copy(sheet = DaySheet.Settings) },
            ai =
                AiSettingsState(
                    provider = AiProvider.CUSTOM,
                    model = "qwen3-vl",
                    baseUrl = "http://192.168.1.20:8080/v1",
                    check = KeyCheck.Failed(EstimationException.Reason.OFFLINE),
                ),
        )

    private val searchCandidates =
        persistentListOf(
            dev.antomanc.kateki.ui.day.FoodSearchCandidate(
                foodKey = "crea_pasta_raw",
                name = "Pasta di semola",
                defaultGrams = 80,
                per100g =
                    dev.antomanc.kateki.core.model
                        .Nutrients(353.0, 10.9, 72.2, 1.4),
                weightState = dev.antomanc.kateki.core.model.WeightState.RAW,
                source = dev.antomanc.kateki.core.model.NutritionSource.CREA,
                fromMemory = true,
            ),
            dev.antomanc.kateki.ui.day.FoodSearchCandidate(
                foodKey = "crea_olive_oil",
                name = "Olio EVO",
                defaultGrams = 10,
                per100g =
                    dev.antomanc.kateki.core.model
                        .Nutrients(899.0, 0.0, 0.0, 99.9),
                weightState = dev.antomanc.kateki.core.model.WeightState.AS_SERVED,
                source = dev.antomanc.kateki.core.model.NutritionSource.CREA,
                isAddedFat = true,
            ),
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun foodSearchWashi() =
        capture(
            "food_search_360",
            dark = false,
            state {
                copy(
                    sheet = DaySheet.FoodSearch(pasta.id),
                    foodSearchQuery = "pasta",
                    foodSearchResults = searchCandidates,
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun foodSearchSumi() =
        capture(
            "food_search_360",
            dark = true,
            state {
                copy(
                    sheet = DaySheet.FoodSearch(pasta.id),
                    foodSearchQuery = "pasta",
                    foodSearchResults = searchCandidates,
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingWashi() =
        capture(
            "onboarding_360",
            dark = false,
            state(emptyList()) { copy(settings = settings.copy(onboardingDone = false, ai = null)) },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun onboardingSumi() =
        capture(
            "onboarding_360",
            dark = true,
            state(emptyList()) { copy(settings = settings.copy(onboardingDone = false, ai = null)) },
        )

    private val trainingSettings =
        settings.copy(trainingTargets = TrainingTargets(enabled = true, training = Targets.DEFAULT_TRAINING))

    @Test
    @Config(qualifiers = COMPACT)
    fun dayTraining360Washi() =
        capture(
            "day_training_360",
            dark = false,
            state {
                copy(
                    settings = trainingSettings,
                    dayKind = DayKind.TRAINING,
                    summary = NutritionCalculator.summary(demo, Targets.DEFAULT_TRAINING),
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun dayTraining360Sumi() =
        capture(
            "day_training_360",
            dark = true,
            state {
                copy(
                    settings = trainingSettings,
                    dayKind = DayKind.TRAINING,
                    summary = NutritionCalculator.summary(demo, Targets.DEFAULT_TRAINING),
                )
            },
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsTrainingWashi() =
        capture(
            "settings_training_360",
            dark = false,
            state { copy(sheet = DaySheet.Settings, settings = trainingSettings) },
            scrollTo = "Obiettivi giorno di allenamento",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsTrainingSumi() =
        capture(
            "settings_training_360",
            dark = true,
            state { copy(sheet = DaySheet.Settings, settings = trainingSettings) },
            scrollTo = "Obiettivi giorno di allenamento",
        )

    private val demoSnapshot =
        MetabolicSnapshot(
            trendPoints =
                listOf(
                    WeightTrendPoint(today.minusDays(13), 75.8, 75.8),
                    WeightTrendPoint(today.minusDays(11), 76.2, 75.9),
                    WeightTrendPoint(today.minusDays(9), 75.4, 75.7),
                    WeightTrendPoint(today.minusDays(7), 75.6, 75.6),
                    WeightTrendPoint(today.minusDays(5), 75.1, 75.4),
                    WeightTrendPoint(today.minusDays(3), 75.3, 75.3),
                    WeightTrendPoint(today.minusDays(1), 74.9, 75.1),
                    WeightTrendPoint(today, 74.8, 75.0),
                ),
            latestRawKg = 74.8,
            latestEwmaKg = 75.0,
            weeklyWeightDeltaKg = -0.35,
            estimatedTdee = 2480,
            confidence = TdeeConfidence.CONFIDENT,
            weighInCount = 8,
            validIntakeDays = 14,
            weeklySummary =
                WeeklyIntakeSummary(
                    avgKcal = 2050,
                    avgProtein = 148,
                    avgCarbs = 235,
                    avgFat = 58,
                    daysLogged = 7,
                    adherencePct = 91,
                    dailyBars =
                        listOf(
                            DayIntake(today.minusDays(6), RoundedNutrients(2120, 150, 240, 60)),
                            DayIntake(today.minusDays(5), RoundedNutrients(1980, 145, 225, 55)),
                            DayIntake(today.minusDays(4), RoundedNutrients(2210, 155, 260, 62)),
                            DayIntake(today.minusDays(3), RoundedNutrients(1940, 142, 218, 54)),
                            DayIntake(today.minusDays(2), RoundedNutrients(2080, 148, 240, 58)),
                            DayIntake(today.minusDays(1), RoundedNutrients(2020, 146, 230, 57)),
                            DayIntake(today, RoundedNutrients(2000, 150, 232, 58)),
                        ),
                ),
            proposal =
                TargetProposal(
                    targets = Targets(2040, 135, 240, 60),
                    deltaKcal = -160,
                    estimatedTdee = 2480,
                ),
        )

    private fun trendState() =
        state {
            copy(
                sheet = DaySheet.Trend,
                metabolic = demoSnapshot,
                settings = settings.copy(adaptive = AdaptiveSettings(enabled = true, goalMode = GoalMode.CUT)),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun trend360Washi() = capture("trend_360", dark = false, trendState())

    @Test
    @Config(qualifiers = COMPACT)
    fun trend360Sumi() = capture("trend_360", dark = true, trendState())

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trend720Washi() = capture("trend_720", dark = false, trendState())
}

internal object NoBackupActions : BackupActions {
    override fun suggestedName() = "kateki-backup.zip"

    override fun onExport(uri: String) = Unit

    override fun onRestore(uri: String) = Unit
}

internal object NoAiActions : AiSettingsActions {
    override fun onProviderSelect(provider: AiProvider) = Unit

    override fun onApiKeySave(key: String) = Unit

    override fun onApiKeyClear() = Unit

    override fun onModelChange(model: String) = Unit

    override fun onFastModelChange(model: String) = Unit

    override fun onBaseUrlChange(baseUrl: String) = Unit

    override fun onLocalFastPathToggle(enabled: Boolean) = Unit

    override fun onCheck() = Unit
}

internal object NoActions : DayActions {
    override fun onDraftChange(text: String) = Unit

    override fun onRepeatMeal() = Unit

    override fun onSplitMeal(share: Double) = Unit

    override fun onUpdateMealTime(time: LocalTime) = Unit

    override fun onOpenFoodSearch() = Unit

    override fun onSubmit() = Unit

    override fun onDictate() = Unit

    override fun onDictationDenied() = Unit

    override fun onOpenCamera() = Unit

    override fun onBarcode(code: String) = Unit

    override fun onPhotoTaken(uri: String) = Unit

    override fun onPhotoFailed() = Unit

    override fun onRemovePhoto() = Unit

    override fun onCameraDenied() = Unit

    override fun onMealClick(mealId: Long) = Unit

    override fun onDismissSheet() = Unit

    override fun onClarificationAnswer(
        mealId: Long,
        optionIndex: Int,
    ) = Unit

    override fun onItemClick(itemId: Long) = Unit

    override fun onGramsChange(
        itemId: Long,
        grams: Int,
    ) = Unit

    override fun onGramsSettle(itemId: Long) = Unit

    override fun onRemoveItem(itemId: Long) = Unit

    override fun onToggleItemWeightState(itemId: Long) = Unit

    override fun onDeleteMeal(mealId: Long) = Unit

    override fun onToastAction() = Unit

    override fun onSaveAsPreset() = Unit

    override fun onRefine(instruction: String) = Unit

    override fun onQuickAdd(presetId: Long) = Unit

    override fun onDeletePreset(presetId: Long) = Unit

    override fun onRenamePreset(
        presetId: Long,
        name: String,
    ) = Unit

    override fun onFoodSearchQueryChange(query: String) = Unit

    override fun onAddIngredient(candidate: dev.antomanc.kateki.ui.day.FoodSearchCandidate) = Unit

    override fun onCloseFoodSearch() = Unit

    override fun onPreviousDay() = Unit

    override fun onNextDay() = Unit

    override fun onJumpToToday() = Unit

    override fun onCopyPreviousDay() = Unit

    override fun onToggleDayKind() = Unit

    override fun onCompleteOnboarding(openSettings: Boolean) = Unit

    override fun onOpenSettings() = Unit

    override fun onThemeChange(theme: ThemePreference) = Unit

    override fun onDietProfileChange(profile: DietaryProfile) = Unit

    override fun onDietNotesChange(notes: String) = Unit

    override fun onTargetsChange(targets: Targets) = Unit

    override fun onTrainingTargetsChange(trainingTargets: TrainingTargets) = Unit

    override fun onAdaptiveSettingsChange(adaptive: AdaptiveSettings) = Unit

    override fun onHealthConnectChange(enabled: Boolean) = Unit

    override fun onOpenTrend() = Unit

    override fun onLogWeight(weightKg: Double) = Unit

    override fun onApplyTargetProposal() = Unit

    override fun onToastTimeout(toastId: Long) = Unit

    override fun onQuickLog(request: QuickLog) = Unit

    override fun onQuickLogHandled() = Unit
}
