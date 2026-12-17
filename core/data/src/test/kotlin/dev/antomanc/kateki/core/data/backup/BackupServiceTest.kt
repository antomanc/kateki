package dev.antomanc.kateki.core.data.backup

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomFoodMemoryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.RoomWeightRepository
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.plan.PhaseClosure
import dev.antomanc.kateki.core.data.plan.RoomPlanRepository
import dev.antomanc.kateki.core.data.plan.closedWith
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.CheckInDecision
import dev.antomanc.kateki.core.model.CycleStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.GuardrailSnapshot
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseCloseReason
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.SignalLevel
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupServiceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val database = KatekiDatabase.inMemory()
    private val diary = RoomDiaryRepository(database, clock)
    private val presets = RoomPresetRepository(database, clock)
    private val memory = RoomFoodMemoryRepository(database, clock)
    private val plan = RoomPlanRepository(database)
    private val weights = RoomWeightRepository(database, clock)
    private val mine =
        UserSettings(
            theme = ThemePreference.SUMI,
            diet = DietPreferences(DietaryProfile.VEGAN, "soy drink"),
            ai = AiConfig(AiProvider.ANTHROPIC, "claude-opus-5-5"),
            healthConnect = true,
            plan =
                PlanSettings(
                    mode = PlanMode.COLLABORATIVE,
                    profile = BodyProfile(Sex.FEMALE, 1994, 168, ActivityLevel.LIGHT, TrainingExperience.INTERMEDIATE, 27.5),
                    goal = PlanGoal(GoalDirection.LOSE, 0.5, targetWeightKg = 70.0),
                    proteinPerKg = 2.0,
                    lastCheckIn = LocalDate.of(2026, 11, 30),
                    autoMacros = false,
                    dismissedGuardrails = mapOf("CUT_DURATION" to 21),
                    intakeReviews = mapOf("2026-10-10" to dev.antomanc.kateki.core.model.IntakeReview.FAST),
                ),
            supplements =
                listOf(
                    Supplement(1, "D3", mapOf(Nutrient.VITAMIN_D to 25.0), setOf(DayOfWeek.MONDAY), LocalDate.of(2026, 11, 1)),
                    Supplement(2, "B12", mapOf(Nutrient.VITAMIN_B12 to 250.0), since = LocalDate.of(2026, 10, 1)),
                ),
        )
    private val budgets =
        listOf(
            PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2100, 130, 240, 70)),
            PlanBudget(
                LocalDate.of(2026, 11, 30),
                Targets(2000, 150, 200, 65),
                TrainingSplit(enabled = true, days = setOf(DayOfWeek.TUESDAY)),
                BudgetOrigin.CHECK_IN,
            ),
        )
    private val settings = InMemorySettingsRepository(mine)
    private val bulk =
        Phase(
            id = "bulk",
            kind = PhaseKind.BULK,
            strategy = PhaseStrategy.LEAN_BULK,
            startDate = LocalDate.of(2026, 3, 2),
            startWeightKg = 70.2,
            targetWeightKg = 74.0,
            startRatePct = 0.25,
            endRatePct = 0.25,
            startTdeeKcal = 2300,
        )
    private val cut =
        Phase(
            id = "cut",
            kind = PhaseKind.CUT,
            strategy = PhaseStrategy.INVERSE_CUT,
            startDate = LocalDate.of(2026, 9, 7),
            startWeightKg = 75.8,
            targetWeightKg = 70.0,
            plannedWeeks = 16,
            startRatePct = 0.9,
            endRatePct = 0.35,
            startTdeeKcal = 2550,
            maxProgressRatio = 0.62,
            scheduledBreakEveryWeeks = 8,
            scheduledBreakWeeks = 2,
            dietBreaks =
                listOf(
                    DietBreak(LocalDate.of(2026, 11, 2), 14, LocalDate.of(2026, 11, 16), preBreakKcal = 1850, reason = "SCHEDULED"),
                    DietBreak(LocalDate.of(2026, 11, 30), 7, preBreakKcal = 1800),
                ),
        )
    private val bulkClosure =
        PhaseClosure(
            cut.startDate,
            PhaseCloseReason.TARGET_REACHED,
            endWeightKg = 74.1,
            endTdeeKcal = 2600,
            avgAdherencePct = 88,
            avgKcal = 2650,
        )
    private val checkIns =
        listOf(
            WeeklyCheckInLog(
                id = "w1",
                date = LocalDate.of(2026, 11, 23),
                phaseId = "cut",
                trendWeightKg = 72.4,
                estimatedTdeeKcal = 2480,
                previousKcal = 1850,
                proposedKcal = 1800,
                appliedKcal = 1800,
                appliedProteinG = 150,
                appliedCarbsG = 170,
                appliedFatG = 56,
                decision = CheckInDecision.APPLIED,
                biofeedback = Biofeedback(SignalLevel.GOOD, SignalLevel.MODERATE, SignalLevel.LOW, null, CycleStatus.REGULAR),
            ),
            WeeklyCheckInLog(
                id = "w2",
                date = LocalDate.of(2026, 11, 30),
                phaseId = "cut",
                trendWeightKg = null,
                estimatedTdeeKcal = null,
                previousKcal = 1800,
                proposedKcal = 1800,
                appliedKcal = 2150,
                appliedProteinG = 150,
                appliedCarbsG = 255,
                appliedFatG = 56,
                decision = CheckInDecision.DIET_BREAK,
                guardrails =
                    listOf(
                        GuardrailSnapshot(GuardrailKind.CUT_DURATION, GuardrailLevel.ADVISORY),
                        GuardrailSnapshot(GuardrailKind.BIOFEEDBACK_FATIGUE, GuardrailLevel.LIMIT),
                    ),
            ),
        )

    private suspend fun assertPhasesRestored(phases: List<Phase>) {
        assertThat(plan.observeAllPhases().first()).isEqualTo(phases)
        assertThat(plan.observeActivePhase().first()).isEqualTo(cut)
        assertThat(plan.observePhaseHistory().first()).containsExactly(bulk.closedWith(bulkClosure))
        assertThat(plan.observeCheckInLogs().first()).containsExactly(checkIns[1], checkIns[0]).inOrder()
    }

    /** A bulk closed into the current cut, and two check-ins of the cut. */
    private suspend fun seedPhases() {
        plan.startPhase(bulk)
        plan.startPhase(cut, bulkClosure)
        checkIns.forEach { plan.recordCheckIn(it) }
    }

    @After
    fun close() = database.close()

    private var restores = 0

    private fun service(photos: File) = BackupService(database, settings, photos, "1.0", clock, afterRestore = { restores++ })

    private val pasta =
        MealItem(
            7,
            "usda_1",
            "Pasta",
            220.0,
            Nutrients(158.0, 5.8, 31.0, 0.9),
            WeightState.COOKED,
            NutritionSource.USDA,
            micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 1.8, Nutrient.IRON to 0.5)),
        )
    private val oil =
        MealItem(
            8,
            "crea_9",
            "Olio",
            10.0,
            Nutrients(899.0, 0.0, 0.0, 99.9),
            WeightState.AS_SERVED,
            NutritionSource.CREA,
            isAddedFat = true,
        )

    @Test
    fun `a backup restores meals, photos, usuals, portions and settings, but not the device's switches`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val photo = File(photos, "a.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val uri = Uri.fromFile(photo).toString()
            diary.upsert(
                today,
                Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta, oil), input = MealInput("pasta e olio", uri)), uri),
            )
            diary.upsert(today, Meal(2, LocalTime.of(20, 0), "Zuppa", MealState.Pending(MealInput("zuppa"))))
            presets.add(Preset(3, "Colazione", listOf(pasta)))
            val pack = pasta.copy(id = 4, foodKey = "off_8001234567890", name = "Pasta integrale", source = NutritionSource.OFF)
            memory.rememberProduct(pack)
            budgets.forEach { plan.put(it) }
            plan.setDayKind(today, DayKind.TRAINING)
            weights.log(today, 74.6)
            seedPhases()
            val phases = plan.observeAllPhases().first()
            val out = ByteArrayOutputStream()

            val exported = service(photos).export(out)

            assertThat(exported).isEqualTo(BackupSummary(meals = 2, presets = 1, photos = 1))
            val before = diary.meals(today).first()
            val learned = memory.top(5)
            // The backup goes to a fresh install: empty data, other settings, no photos.
            database.backup().clearMeals()
            database.backup().clearPresets()
            database.backup().clearMemories()
            database.backup().clearPlanBudgets()
            database.backup().clearDayKinds()
            database.backup().clearWeightLogs()
            database.backup().clearPhases()
            database.backup().clearCheckInLogs()
            photo.delete()
            settings.update { UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.OMNIVORE)) }

            val restored = service(photos).restore(ByteArrayInputStream(out.toByteArray()))

            assertThat(restored).isEqualTo(exported)
            assertThat(restores).isEqualTo(1)
            val after = diary.meals(today).first()
            assertThat(after.first()).isEqualTo(before.first())
            assertThat(after.last().status).isEqualTo(MealStatus.ERROR)
            assertThat(File(photos, "a.webp").readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
            assertThat(
                presets.presets
                    .first()
                    .single()
                    .items,
            ).containsExactly(pasta)
            assertThat(memory.top(5)).isEqualTo(learned)
            assertThat(plan.budgets.first()).isEqualTo(budgets)
            assertThat(plan.dayKinds(today, today).first()).containsExactly(today, DayKind.TRAINING)
            assertThat(
                weights.weights
                    .first()
                    .single()
                    .weightKg,
            ).isWithin(1e-6).of(74.6)
            assertPhasesRestored(phases)
            val now = settings.settings.first()
            assertThat(now.copy(healthConnect = true)).isEqualTo(mine)
            assertThat(now.healthConnect).isFalse()
        }

    @Test
    fun `a version 7 backup preserves meal groupId across export and restore`() =
        runTest {
            val photos = temp.newFolder("meal_photos_v7")
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta)), groupId = "sit-1"))
            diary.upsert(today, Meal(2, LocalTime.of(13, 20), "Olio", MealState.Ready(listOf(oil)), groupId = "sit-1"))
            val out = ByteArrayOutputStream()

            service(photos).export(out)
            database.backup().clearMeals()
            service(photos).restore(ByteArrayInputStream(out.toByteArray()))

            val restored = diary.meals(today).first()
            assertThat(restored.map { it.groupId }).containsExactly("sit-1", "sit-1")
        }

    @Test
    fun `a version 2 backup turns its targets, training targets, goal and day overrides into the plan`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val old =
                mapOf(
                    "targets" to target(2100, 130, 240, 70),
                    "trainingTargets" to
                        JsonObject(
                            mapOf(
                                "enabled" to JsonPrimitive(true),
                                "training" to target(2420, 145, 310, 70),
                                "trainingDays" to JsonArray(listOf(1, 3, 5).map(::JsonPrimitive)),
                            ),
                        ),
                    "goal" to
                        JsonObject(
                            mapOf(
                                "mode" to JsonPrimitive("CUT"),
                                "weeklyRateKg" to JsonPrimitive(-0.4),
                                "proteinPerKg" to JsonPrimitive(2.0),
                            ),
                        ),
                )
            val overrides = listOf(dailyTarget(today, 2420), dailyTarget(today.minusDays(1), 2100))

            service(photos).restore(legacyBackup(photos, version = 2, old, overrides))

            val budget = plan.budgets.first().single()
            // Three training days at 2420 and four rest days at 2100 average to 2237; 2420 is 15 % over 2100.
            assertThat(budget.average.kcal).isEqualTo(2237)
            assertThat(budget.training).isEqualTo(TrainingSplit(true, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), 15))
            assertThat(plan.dayKinds(today.minusDays(1), today).first())
                .containsExactly(today, DayKind.TRAINING, today.minusDays(1), DayKind.REST)
            val now = settings.settings.first().plan
            assertThat(now.mode).isEqualTo(PlanMode.COLLABORATIVE)
            assertThat(now.goal).isEqualTo(PlanGoal(GoalDirection.LOSE, 0.5))
            assertThat(now.proteinPerKg).isEqualTo(2.0)
        }

    @Test
    fun `a version 1 backup, from before targets by day and the weight log, still restores`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta, oil))))
            settings.update { it.copy(healthWeight = true) }

            service(photos).restore(legacyBackup(photos, version = 1, mapOf("targets" to target(2100, 130, 240, 70))))

            // Version 1 carried no nutrients: they stay unknown until the backfill looks them up.
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items,
            ).containsExactly(pasta.copy(micronutrientsPer100g = Micronutrients.UNKNOWN), oil)
            assertThat(
                plan.budgets.first(),
            ).containsExactly(PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2100, 130, 240, 70), origin = BudgetOrigin.MANUAL))
            val now = settings.settings.first()
            assertThat(now.plan.mode).isEqualTo(PlanMode.MANUAL)
            assertThat(now.healthWeight).isTrue()
        }

    @Test
    fun `a version 3 backup, from before nutrients and supplements, leaves its rows for the backfill`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta, oil))))
            presets.add(Preset(3, "Colazione", listOf(pasta)))
            val pack = pasta.copy(id = 4, foodKey = "off_8001234567890", name = "Pasta integrale", source = NutritionSource.OFF)
            memory.rememberProduct(pack)
            val backup = legacyBackup(photos, version = 3, oldSettings = emptyMap(), keepPlan = true)
            val onThisPhone = listOf(Supplement(9, "Iron", mapOf(Nutrient.IRON to 14.0), since = today))
            settings.update { it.copy(supplements = onThisPhone) }

            service(photos).restore(backup)

            // The backup knows no supplements: the phone's stay.
            assertThat(settings.settings.first().supplements).isEqualTo(onThisPhone)

            val backfill = database.nutrientBackfill()
            assertThat(backfill.itemsWithoutNutrients().map { it.id }).containsExactly(pasta.id, oil.id)
            assertThat(backfill.presets().single().itemsJson).doesNotContain("nutrients")
            assertThat(backfill.memories().single().macrosPer100gJson).doesNotContain("nutrients")
            assertThat(restores).isEqualTo(1)
            // Unknown until the backfill runs, never zero.
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .first()
                    .micronutrientsPer100g,
            ).isEqualTo(Micronutrients.UNKNOWN)
        }

    @Test
    fun `a version 5 backup, from before phases, clears the phases and check-ins and takes the new settings' defaults`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            budgets.forEach { plan.put(it) }
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta, oil))))
            val backup = legacyBackup(photos, version = 5, oldSettings = emptyMap(), keepPlan = true)
            // Phases and check-ins made on this phone after that backup was taken.
            seedPhases()

            service(photos).restore(backup)

            assertThat(plan.observeAllPhases().first()).isEmpty()
            assertThat(plan.observeCheckInLogs().first()).isEmpty()
            assertThat(plan.budgets.first()).isEqualTo(budgets)
            // Version 5 knew nutrients and supplements: they come back as they were.
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items,
            ).containsExactly(pasta, oil)
            val now = settings.settings.first()
            assertThat(now.supplements).isEqualTo(mine.supplements)
            assertThat(now.plan).isEqualTo(
                mine.plan.copy(
                    profile = mine.plan.profile.copy(experience = null, bodyFatPct = null),
                    autoMacros = true,
                    dismissedGuardrails = emptyMap(),
                    intakeReviews = emptyMap(),
                ),
            )
        }

    @Test
    fun `a backup with a phase date this version cannot read is refused, and nothing changes`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            seedPhases()
            val out = ByteArrayOutputStream()
            service(photos).export(out)
            val tampered = rewriteEntry(out.toByteArray()) { it.replace("\"2026-03-02\"", "\"spring\"") }
            plan.closeActivePhase(PhaseClosure(today, PhaseCloseReason.USER_CHANGED))
            val before = plan.observeAllPhases().first()

            val error = runCatching { service(photos).restore(ByteArrayInputStream(tampered)) }.exceptionOrNull()

            assertThat(error).isInstanceOf(InvalidBackupException::class.java)
            assertThat(plan.observeAllPhases().first()).isEqualTo(before)
            assertThat(plan.observeCheckInLogs().first()).hasSize(2)
        }

    /** The archive with its JSON entry passed through [edit]. */
    private fun rewriteEntry(
        zipped: ByteArray,
        edit: (String) -> String,
    ): ByteArray {
        val rewritten = ByteArrayOutputStream()
        ZipOutputStream(rewritten).use { zip ->
            ZipInputStream(ByteArrayInputStream(zipped)).use { source ->
                generateSequence { source.nextEntry }.forEach { entry ->
                    zip.putNextEntry(ZipEntry(entry.name))
                    val bytes = source.readBytes()
                    zip.write(if (entry.name == BackupService.ENTRY) edit(bytes.decodeToString()).encodeToByteArray() else bytes)
                }
            }
        }
        return rewritten.toByteArray()
    }

    private fun target(
        kcal: Int,
        protein: Int,
        carbs: Int,
        fat: Int,
    ) = JsonObject(
        mapOf("kcal" to kcal, "protein" to protein, "carbs" to carbs, "fat" to fat).mapValues { JsonPrimitive(it.value) },
    )

    private fun dailyTarget(
        date: LocalDate,
        kcal: Int,
    ) = JsonObject(mapOf("date" to JsonPrimitive(date.toString()), "kcal" to JsonPrimitive(kcal)))

    /**
     * This notebook exported, then rewritten the way an older version wrote it: [oldSettings] in
     * place of the plan, [overrides] as daily targets, and no plan tables.
     */
    private suspend fun legacyBackup(
        photos: File,
        version: Int,
        oldSettings: Map<String, JsonElement>,
        overrides: List<JsonElement> = emptyList(),
        keepPlan: Boolean = false,
    ): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        service(photos).export(out)
        val old = ByteArrayOutputStream()
        ZipOutputStream(old).use { zip ->
            ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { source ->
                generateSequence { source.nextEntry }.forEach { entry ->
                    zip.putNextEntry(ZipEntry(entry.name))
                    val bytes = source.readBytes()
                    zip.write(if (entry.name == BackupService.ENTRY) downgrade(bytes, version, oldSettings, overrides, keepPlan) else bytes)
                }
            }
        }
        database.backup().clearMeals()
        database.backup().clearPresets()
        database.backup().clearMemories()
        return ByteArrayInputStream(old.toByteArray())
    }

    private fun downgrade(
        bytes: ByteArray,
        version: Int,
        oldSettings: Map<String, JsonElement>,
        overrides: List<JsonElement>,
        keepPlan: Boolean,
    ): ByteArray {
        val parsed = Json.parseToJsonElement(bytes.decodeToString())
        val exported = (if (version < NUTRIENTS_VERSION) stripNutrients(parsed) else parsed).jsonObject
        // Backups before version 5 carry no supplements; before version 6, no phases, check-ins or their settings.
        val exportedSettings = exported.getValue("settings").jsonObject
        val olderPlan = exportedSettings["plan"]?.let { "plan" to JsonObject(it.jsonObject - PHASE_PLAN_FIELDS - "intakeReviews") }
        val unknown = if (version < SUPPLEMENTS_VERSION) setOf("supplements") else emptySet()
        val olderSettings = JsonObject(exportedSettings - unknown + listOfNotNull(olderPlan))
        val root = JsonObject(exported - setOf("phases", "checkInLogs") + ("settings" to olderSettings))
        if (keepPlan) return JsonObject(root + ("version" to JsonPrimitive(version))).toString().encodeToByteArray()
        val settings = JsonObject(root.getValue("settings").jsonObject - "plan" + oldSettings)
        val dropped = setOf("planBudgets", "dayKinds") + if (version < 2) setOf("weightLogs") else emptySet()
        val rewritten =
            root - dropped + mapOf("version" to JsonPrimitive(version), "settings" to settings, "dailyTargets" to JsonArray(overrides))
        return JsonObject(rewritten).toString().encodeToByteArray()
    }

    private companion object {
        const val NUTRIENTS_VERSION = 4
        const val SUPPLEMENTS_VERSION = 5
        val PHASE_PLAN_FIELDS = setOf("experience", "bodyFatPct", "autoMacros", "dismissedGuardrails")
    }

    /** Backups before version 4 carry no nutrients anywhere. */
    private fun stripNutrients(element: JsonElement): JsonElement =
        when (element) {
            is JsonObject -> JsonObject((element - "nutrients").mapValues { stripNutrients(it.value) })
            is JsonArray -> JsonArray(element.map { stripNutrients(it) })
            else -> element
        }

    @Test
    fun `entries that climb out of the photo folder are ignored, and a foreign zip is refused`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val out = ByteArrayOutputStream()
            service(photos).export(out)
            val tampered = ByteArrayOutputStream()
            ZipOutputStream(tampered).use { zip ->
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { source ->
                    generateSequence { source.nextEntry }.forEach { entry ->
                        zip.putNextEntry(ZipEntry(entry.name))
                        source.copyTo(zip)
                    }
                }
                zip.putNextEntry(ZipEntry("photos/../../evil.txt"))
                zip.write(byteArrayOf(9))
            }

            service(photos).restore(ByteArrayInputStream(tampered.toByteArray()))

            assertThat(File(photos.parentFile, "evil.txt").exists()).isFalse()
            val foreign = ByteArrayOutputStream().also { ZipOutputStream(it).use { zip -> zip.putNextEntry(ZipEntry("other.json")) } }
            val error = runCatching { service(photos).restore(ByteArrayInputStream(foreign.toByteArray())) }.exceptionOrNull()
            assertThat(error).isInstanceOf(InvalidBackupException::class.java)
        }

    @Test
    fun `a backup with a supplement this version cannot read is refused, and nothing changes`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            diary.upsert(today, Meal(1, LocalTime.of(13, 10), "Pasta", MealState.Ready(listOf(pasta))))
            val out = ByteArrayOutputStream()
            service(photos).export(out)
            val tampered = ByteArrayOutputStream()
            ZipOutputStream(tampered).use { zip ->
                ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { source ->
                    generateSequence { source.nextEntry }.forEach { entry ->
                        zip.putNextEntry(ZipEntry(entry.name))
                        val text = source.readBytes().decodeToString()
                        zip.write(
                            (
                                if (entry.name ==
                                    BackupService.ENTRY
                                ) {
                                    text.replace("\"2026-11-01\"", "\"someday\"")
                                } else {
                                    text
                                }
                            ).encodeToByteArray(),
                        )
                    }
                }
            }
            diary.upsert(today, Meal(2, LocalTime.of(20, 0), "Zuppa", MealState.Ready(emptyList())))

            val error = runCatching { service(photos).restore(ByteArrayInputStream(tampered.toByteArray())) }.exceptionOrNull()

            assertThat(error).isInstanceOf(InvalidBackupException::class.java)
            assertThat(diary.meals(today).first().map { it.id }).containsExactly(1L, 2L)
            assertThat(settings.settings.first().supplements).isEqualTo(mine.supplements)
        }

    @Test
    fun `restore drops legacy non-scanned memories while keeping scanned products`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val pack = pasta.copy(id = 4, foodKey = "off_8001234567890", name = "Pasta integrale", source = NutritionSource.OFF)
            memory.rememberProduct(pack)
            // Seed a legacy non-off_ row directly as an older backup would contain.
            memory.rememberProduct(oil)
            val out = ByteArrayOutputStream()
            service(photos).export(out)

            database.backup().clearMemories()
            service(photos).restore(ByteArrayInputStream(out.toByteArray()))

            assertThat(memory.top(10).map { it.canonicalKey }).containsExactly("off_8001234567890")
        }
}
