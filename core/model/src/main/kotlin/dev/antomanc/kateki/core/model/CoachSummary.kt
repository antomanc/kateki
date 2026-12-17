package dev.antomanc.kateki.core.model

import dev.antomanc.kateki.core.model.CoachFormat.amount
import dev.antomanc.kateki.core.model.CoachFormat.describe
import dev.antomanc.kateki.core.model.CoachFormat.label
import dev.antomanc.kateki.core.model.CoachFormat.one
import dev.antomanc.kateki.core.model.CoachFormat.plain
import dev.antomanc.kateki.core.model.CoachFormat.short
import dev.antomanc.kateki.core.model.CoachFormat.signed
import dev.antomanc.kateki.core.model.CoachPhases.checkIns
import dev.antomanc.kateki.core.model.CoachPhases.guardrails
import dev.antomanc.kateki.core.model.CoachPhases.pastPhases
import java.time.DayOfWeek
import java.time.LocalDate

/** One day of the coach export: its meals, its targets and the morning weigh-in. */
data class CoachDay(
    val date: LocalDate,
    val meals: List<Meal>,
    val targets: Targets,
    val kind: DayKind?,
    val weightKg: Double?,
)

/**
 * Everything the coach export reads, gathered by the app. [days] run oldest first and end today.
 * The phase fields are optional: without them the export reads as before.
 */
data class CoachInput(
    val days: List<CoachDay>,
    val plan: PlanSettings,
    val diet: DietPreferences,
    val snapshot: MetabolicSnapshot?,
    val nutrients: NutrientReport?,
    val supplements: List<Supplement>,
    val activePhase: Phase? = null,
    val pastPhases: List<Phase> = emptyList(),
    val checkInLogs: List<WeeklyCheckInLog> = emptyList(),
    val guardrails: GuardrailReport? = null,
)

/**
 * A compact Markdown summary of the last days, for pasting into any AI assistant (issue #2,
 * tier 1). English and plain numbers keep it short and readable by every model; meal titles stay
 * as the person wrote them. Only ready meals count, as in the diary's totals.
 */
object CoachSummary {
    const val DAYS = 14

    /** Enough for a fortnight of ordinary days; beyond it the oldest meal lines go. */
    private const val MAX_MEALS = 100
    private const val MAX_NAME = 80
    private const val MAX_NOTES = 200

    fun markdown(input: CoachInput): String =
        buildString {
            val first = input.days.firstOrNull()?.date
            val last = input.days.lastOrNull()?.date
            appendLine("# Kateki food log: $first to $last")
            appendLine()
            appendLine(
                "Logged in Kateki. Values come from food tables (USDA, curated rows, Open Food Facts) where an item " +
                    "matched, otherwise from an AI estimate. $last is today and may be incomplete.",
            )
            person(input)
            guardrails(input.guardrails)
            body(input.snapshot)
            days(input.days, input.snapshot?.diaryWindow.orEmpty())
            week(input.snapshot, input.nutrients)
            supplements(input.supplements)
            checkIns(input.checkInLogs)
            pastPhases(input.pastPhases)
            meals(input.days)
        }.trimEnd() + "\n"

    private fun StringBuilder.person(input: CoachInput) {
        val profile = input.plan.profile
        val facts =
            listOfNotNull(
                profile.sex
                    ?.takeIf { it != Sex.UNSPECIFIED }
                    ?.name
                    ?.lowercase(),
                profile.birthYear?.let { year ->
                    input.days
                        .lastOrNull()
                        ?.date
                        ?.year
                        ?.minus(year)
                        ?.let { "about $it years" }
                },
                profile.heightCm?.let { "$it cm" },
                profile.activity?.let { "activity ${it.name.lowercase().replace('_', ' ')}" },
            ) + CoachPhases.profileFacts(profile)
        val goal = input.plan.goal
        section("Person")
        if (facts.isNotEmpty()) appendLine("- ${facts.joinToString(", ")}")
        appendLine(
            "- Diet: ${input.diet.profile.name.lowercase()}" +
                input.diet.notes
                    .takeIf { it.isNotBlank() }
                    ?.let { " (${plain(it, MAX_NOTES)})" }
                    .orEmpty(),
        )
        val rate = if (goal.direction == GoalDirection.MAINTAIN) "" else " ${one(goal.weeklyRatePct)} % of body weight per week"
        appendLine("- Goal: ${goal.direction.name.lowercase()}$rate" + goal.targetWeightKg?.let { ", target ${one(it)} kg" }.orEmpty())
        val today = input.days.lastOrNull()?.date
        val phase = input.activePhase
        if (phase != null && today != null) {
            CoachPhases.activePhase(phase, input.snapshot?.latestEwmaKg, today).forEach(::appendLine)
        }
    }

    private fun StringBuilder.body(snapshot: MetabolicSnapshot?) {
        val trend = snapshot?.latestEwmaKg ?: return
        section("Body")
        val delta = snapshot.weeklyWeightDeltaKg?.let { ", ${signed(it)} kg per week" }.orEmpty()
        appendLine("- Trend weight ${one(trend)} kg$delta (smoothed from ${snapshot.weighInCount} weigh-ins)")
        snapshot.estimatedTdee?.let { tdee ->
            appendLine("- Estimated expenditure $tdee kcal/day (${snapshot.confidence.name.lowercase()}, from intake and weight trend)")
        }
    }

    private fun StringBuilder.days(days: List<CoachDay>, diary: List<DayIntake>) {
        section("Days")
        appendLine("| Date | Day | kcal | Target | Protein g | Carbs g | Fat g | Weight kg |")
        appendLine("|---|---|---|---|---|---|---|---|")
        days.forEach { day ->
            val eaten = NutritionCalculator.consumed(day.meals)
            val entry = diary.firstOrNull { it.date == day.date }
            val qualifier =
                when {
                    entry?.review != null -> " (${entry.review.name.lowercase()})"
                    entry != null && !entry.complete && eaten.kcal > 0 -> " (excluded)"
                    else -> ""
                }
            val label = "${day.date.dayOfWeek.short()} ${day.date}$qualifier"
            val kind = day.kind?.name?.lowercase() ?: "-"
            val weight = day.weightKg?.let(::one) ?: "-"
            if (entry?.review != IntakeReview.FAST && day.meals.none { it.status == MealStatus.READY }) {
                appendLine(
                    "| $label | $kind | not logged | ${day.targets.kcal} | —/${day.targets.protein} | " +
                        "—/${day.targets.carbs} | —/${day.targets.fat} | $weight |",
                )
            } else {
                appendLine(
                    "| $label | $kind | ${eaten.kcal} | ${day.targets.kcal} | ${eaten.protein}/${day.targets.protein} | " +
                        "${eaten.carbs}/${day.targets.carbs} | ${eaten.fat}/${day.targets.fat} | $weight |",
                )
            }
        }
    }

    private fun StringBuilder.week(
        snapshot: MetabolicSnapshot?,
        nutrients: NutrientReport?,
    ) {
        val summary = snapshot?.weeklySummary?.takeIf { it.daysLogged > 0 } ?: return
        section("Last 7 days")
        appendLine(
            "- Average over ${summary.completeDays.size} complete days: ${summary.avgKcal} kcal (${summary.adherencePct} % of targets), " +
                "protein ${summary.avgProtein} g, carbs ${summary.avgCarbs} g, fat ${summary.avgFat} g",
        )
        val watch = nutrients?.takeIf { it.daysMissing == 0 }?.watch.orEmpty()
        if (watch.isNotEmpty()) appendLine("- Nutrients to watch: ${watch.joinToString("; ") { it.describe() }}")
    }

    private fun StringBuilder.supplements(supplements: List<Supplement>) {
        val active = supplements.filter { it.isActive }
        if (active.isEmpty()) return
        section("Supplements")
        active.forEach { supplement ->
            val doses =
                supplement.doses.entries.joinToString(
                    ", ",
                ) { (nutrient, amount) -> "${nutrient.label()} ${amount(amount)} ${nutrient.unit.label()}" }
            val days =
                if (supplement.days.isEmpty() || supplement.days.size == DayOfWeek.entries.size) {
                    "every day"
                } else {
                    supplement.days.sorted().joinToString(", ") { it.short() }
                }
            appendLine("- ${plain(supplement.name, MAX_NAME)}: $doses, $days")
        }
    }

    /** The latest meals, up to [MAX_MEALS] so a crowded diary still pastes; the daily totals above stay complete. */
    private fun StringBuilder.meals(days: List<CoachDay>) {
        val ready = days.map { day -> day.date to day.meals.filter { it.status == MealStatus.READY }.sortedBy { it.time } }
        val total = ready.sumOf { it.second.size }
        if (total == 0) return
        section("Meals")
        var room = MAX_MEALS
        val kept =
            ready.asReversed().map { (date, meals) ->
                val shown = meals.takeLast(room.coerceAtLeast(0))
                room -= shown.size
                date to shown
            }
        if (total > MAX_MEALS) appendLine("- ${total - MAX_MEALS} earlier meals left out")
        kept.asReversed().filter { it.second.isNotEmpty() }.forEach { (date, meals) ->
            appendLine("- $date: ${meals.joinToString("; ") { "${it.time} ${plain(it.title, MAX_NAME)} ${it.totals.kcal} kcal" }}")
        }
    }

    private fun StringBuilder.section(title: String) {
        appendLine()
        appendLine("## $title")
    }
}
