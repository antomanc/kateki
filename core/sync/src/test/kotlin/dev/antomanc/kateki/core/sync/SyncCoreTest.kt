package dev.antomanc.kateki.core.sync

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.WeightState
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class SyncCoreTest {
    private val today = LocalDate.of(2026, 12, 15)

    private fun sampleItem(
        name: String = "Oats",
        grams: Double = 80.0,
        source: NutritionSource = NutritionSource.USDA,
    ) = SyncMealItem(
        foodKey = "usda_oats",
        name = name,
        grams = grams,
        weightState = WeightState.RAW,
        kcalPer100g = 389.0,
        proteinPer100g = 16.9,
        carbsPer100g = 66.3,
        fatPer100g = 6.9,
        source = source,
        nutrientsPer100g = mapOf("fiber" to 10.6),
    )

    private fun sampleSnapshot(): SyncSnapshotV1 {
        val meal =
            SyncMeal(
                id = "1001",
                date = today.toString(),
                time = "08:00",
                title = "Porridge",
                status = MealStatus.READY,
                items = listOf(sampleItem()),
            )
        return SyncSnapshotV1(
            deviceId = "dev-1",
            syncEpoch = "epoch-1",
            snapshotRevision = 3L,
            capturedAt = "2026-12-15T08:05:00Z",
            zoneId = "Europe/Rome",
            settings = SyncSettings(dietProfile = DietaryProfile.VEGAN, dietNotes = "soy milk"),
            meals = listOf(meal.copy(fingerprint = SyncFingerprint.of(meal))),
            planBudgets =
                listOf(
                    SyncPlanBudget(
                        effectiveFrom = "2026-01-01",
                        kcal = 2_200,
                        protein = 150,
                        carbs = 240,
                        fat = 70,
                        trainingEnabled = true,
                        trainingDays = listOf(1, 3, 5),
                        trainingBonusPct = 15,
                    ),
                ),
            weightLogs = listOf(SyncWeightLog(today.toString(), 74.5, timestampMs = 1_797_321_600_000L)),
        )
    }

    @Test
    fun `fingerprint matches between SyncMeal and domain Meal`() {
        val snapshot = sampleSnapshot()
        val syncMeal = snapshot.meals.single()
        val domainMeal = syncMeal.toDomain()
        assertThat(SyncFingerprint.of(today, domainMeal)).isEqualTo(syncMeal.fingerprint)
    }

    @Test
    fun `validation strips micronutrients from AI_ESTIMATE and rejects corrupt macros`() {
        val aiDraft =
            SyncMealDraft(
                date = today.toString(),
                time = "13:00",
                title = "Pasta",
                items = listOf(sampleItem(source = NutritionSource.AI_ESTIMATE)),
            )
        val valid = SyncValidation.validateDraft(aiDraft, today)
        assertThat(valid).isInstanceOf(SyncValidationResult.Valid::class.java)
        val normalized = (valid as SyncValidationResult.Valid).value
        assertThat(normalized.items.single().nutrientsPer100g).isEmpty()

        val corrupt =
            SyncMealDraft(
                date = today.toString(),
                time = "13:00",
                title = "Broken",
                items =
                    listOf(
                        sampleItem(source = NutritionSource.AI_ESTIMATE).copy(
                            proteinPer100g = 60.0,
                            carbsPer100g = 60.0,
                            fatPer100g = 10.0,
                        ),
                    ),
            )
        assertThat(SyncValidation.validateDraft(corrupt, today)).isInstanceOf(SyncValidationResult.Invalid::class.java)
    }

    @Test
    fun `validation enforces +7 day pre-logging cap`() {
        val ok =
            SyncMealDraft(
                date = today.plusDays(7).toString(),
                time = "12:30",
                title = "Future lunch",
                items = listOf(sampleItem()),
            )
        val tooFar = ok.copy(date = today.plusDays(8).toString())
        assertThat(SyncValidation.validateDraft(ok, today)).isInstanceOf(SyncValidationResult.Valid::class.java)
        assertThat(SyncValidation.validateDraft(tooFar, today)).isInstanceOf(SyncValidationResult.Invalid::class.java)
    }

    @Test
    fun `overlay queues replaces deletes meals and excludes future days from coach context`() {
        val snapshot = sampleSnapshot()
        val syncedMeal = snapshot.meals.single()
        val tomorrow = today.plusDays(1)
        val commands =
            listOf(
                SyncCommand.QueueMeal(
                    commandId = "cmd-1",
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = "2026-12-15T10:00:00Z",
                    meal =
                        SyncMealDraft(
                            date = tomorrow.toString(),
                            time = "13:00",
                            title = "Tomorrow Lunch",
                            items = listOf(sampleItem(grams = 100.0)),
                        ),
                ),
                SyncCommand.ReplaceMeal(
                    commandId = "cmd-2",
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = "2026-12-15T10:05:00Z",
                    target = SyncMealTarget.SyncedMeal(syncedMeal.id, syncedMeal.date, syncedMeal.fingerprint),
                    replacement =
                        SyncMealDraft(
                            date = today.toString(),
                            time = "08:00",
                            title = "Bigger Porridge",
                            items = listOf(sampleItem(grams = 120.0)),
                        ),
                ),
                SyncCommand.SetDayKind(
                    commandId = "cmd-3",
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = "2026-12-15T10:06:00Z",
                    date = tomorrow.toString(),
                    kind = DayKind.TRAINING,
                ),
            )
        val overlay = SyncOverlay.apply(snapshot, commands)
        val todayView = overlay.dayView(today, today)
        assertThat(todayView.meals).hasSize(1)
        assertThat(
            todayView.meals
                .single()
                .meal.title,
        ).isEqualTo("Bigger Porridge")
        assertThat(todayView.meals.single().pendingSync).isTrue()
        assertThat(todayView.summary.consumed.kcal).isEqualTo(467)

        val tomorrowView = overlay.dayView(tomorrow, today)
        assertThat(tomorrowView.isFuture).isTrue()
        assertThat(tomorrowView.targets.kind).isEqualTo(DayKind.TRAINING)
        assertThat(tomorrowView.meals).hasSize(1)

        val coach = overlay.coachInput(today)
        assertThat(coach.days.last().date).isEqualTo(today)
        assertThat(coach.days.none { it.date.isAfter(today) }).isTrue()
    }

    @Test
    fun `overlay ignores stale fingerprint on delete and preserves newer weight timestamp`() {
        val snapshot = sampleSnapshot()
        val syncedMeal = snapshot.meals.single()
        val commands =
            listOf(
                SyncCommand.DeleteMeal(
                    commandId = "cmd-del",
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = "2026-12-15T11:00:00Z",
                    target = SyncMealTarget.SyncedMeal(syncedMeal.id, syncedMeal.date, "sha256:wrong"),
                ),
                SyncCommand.QueueWeight(
                    commandId = "cmd-old-weight",
                    syncEpoch = snapshot.syncEpoch,
                    createdAt = "2026-12-15T11:01:00Z",
                    date = today.toString(),
                    weightKg = 75.2,
                    measuredAtMs = 1_797_300_000_000L,
                ),
            )
        val overlay = SyncOverlay.apply(snapshot, commands)
        assertThat(overlay.dayView(today, today).meals).hasSize(1)
        assertThat(overlay.weights.single().weightKg).isEqualTo(74.5)
    }

    @Test
    fun `non-ready meals redact raw user prompt titles on export`() {
        val pending = Meal(99L, LocalTime.of(12, 0), "secret prompt text", MealState.Pending(MealInput("secret prompt text")))
        val synced = pending.toSyncMeal(today)
        assertThat(synced.status).isEqualTo(MealStatus.PENDING)
        assertThat(synced.title).isEmpty()
        assertThat(synced.items).isEmpty()
    }

    @Test
    fun `review exports as a pending V1 placeholder without proposed ingredients`() {
        val proposal = MealState.Ready(listOf(sampleItem().toDomain(id = 1L)))
        val review = Meal(99L, LocalTime.NOON, "proposed meal", MealState.Review(proposal))
        val synced = review.toSyncMeal(today)
        assertThat(synced.status).isEqualTo(MealStatus.PENDING)
        assertThat(synced.title).isEmpty()
        assertThat(synced.items).isEmpty()
    }

    @Test
    fun `validateWeight enforces timezone date match and rejects future timestamps`() {
        val nowMs = Instant.parse("2026-12-15T12:00:00Z").toEpochMilli()
        val sameDayMs = Instant.parse("2026-12-15T08:00:00Z").toEpochMilli()
        val wrongDayMs = Instant.parse("2026-12-14T20:00:00Z").toEpochMilli()
        val futureMs = Instant.parse("2026-12-15T15:00:00Z").toEpochMilli()

        assertThat(SyncValidation.validateWeight("2026-12-15", 74.0, sameDayMs, today, ZoneOffset.UTC, nowMs))
            .isInstanceOf(SyncValidationResult.Valid::class.java)
        assertThat(SyncValidation.validateWeight("2026-12-15", 74.0, wrongDayMs, today, ZoneOffset.UTC, nowMs))
            .isInstanceOf(SyncValidationResult.Invalid::class.java)
        assertThat(SyncValidation.validateWeight("2026-12-15", 74.0, futureMs, today, ZoneOffset.UTC, nowMs))
            .isInstanceOf(SyncValidationResult.Invalid::class.java)
    }

    @Test
    fun `backup importer parses real v7 flat plan and budget fields`() {
        val snapshot = BackupV7Importer.importJson(SAMPLE_BACKUP_V7_JSON)
        assertThat(snapshot.deviceId).isEqualTo("simulation")
        assertThat(snapshot.settings.dietProfile).isEqualTo(DietaryProfile.VEGAN)
        assertThat(snapshot.settings.plan.sex).isEqualTo(Sex.MALE)
        assertThat(snapshot.settings.plan.activity).isEqualTo(ActivityLevel.MODERATE)
        assertThat(snapshot.settings.plan.goalDirection).isEqualTo(GoalDirection.LOSE)
        assertThat(snapshot.settings.plan.targetWeightKg).isEqualTo(72.0)
        assertThat(snapshot.meals).hasSize(1)
        assertThat(snapshot.meals.single().fingerprint).startsWith("sha256:")
        assertThat(snapshot.planBudgets.single().trainingEnabled).isTrue()
        assertThat(snapshot.planBudgets.single().trainingBonusPct).isEqualTo(20)
    }

    private companion object {
        val SAMPLE_BACKUP_V7_JSON =
            """
            {
              "format": "kateki-backup",
              "version": 7,
              "exportedAt": "2026-12-15T09:00:00Z",
              "app": "0.2.0",
              "settings": {
                "theme": "SYSTEM",
                "diet": { "profile": "VEGAN", "notes": "soy yogurt" },
                "plan": {
                  "mode": "COLLABORATIVE",
                  "sex": "MALE",
                  "birthYear": 1992,
                  "heightCm": 180,
                  "activity": "MODERATE",
                  "direction": "LOSE",
                  "weeklyRatePct": 0.75,
                  "targetWeightKg": 72.0
                },
                "ai": { "provider": "OPENAI", "model": "x", "baseUrl": "https://secret.example" }
              },
              "meals": [
                {
                  "id": 42,
                  "date": "2026-12-15",
                  "time": "12:30",
                  "title": "Tofu bowl",
                  "status": "READY",
                  "items": [
                    {
                      "name": "Tofu",
                      "foodKey": "curated_tofu",
                      "grams": 150.0,
                      "weightState": "AS_SERVED",
                      "per100g": { "kcal": 144.0, "protein": 15.8, "carbs": 1.9, "fat": 8.7 },
                      "source": "CURATED",
                      "nutrients": { "calcium": 350.0 }
                    }
                  ]
                }
              ],
              "presets": [],
              "foodMemory": [],
              "planBudgets": [
                {
                  "effectiveFrom": "2026-01-01",
                  "average": { "kcal": 2100, "protein": 140, "carbs": 230, "fat": 65 },
                  "trainingEnabled": true,
                  "trainingDays": [1, 3, 5],
                  "trainingBonusPct": 20
                }
              ]
            }
            """.trimIndent()
    }
}
