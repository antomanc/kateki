package dev.antomanc.kateki.appfunctions

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import dev.antomanc.kateki.KatekiApplication

/**
 * Android AppFunctions entry point exposing Kateki's local nutrition queries and quick meal
 * logging to on-device system assistants such as Gemini (Android 16+).
 *
 * Every declaration starts disabled (`isEnabled = false`) and is turned on through
 * [AppFunctionsSync] only when the user opts in under Settings.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@AppFunctionServiceEntryPoint(
    serviceName = "KatekiAppFunctionService",
    appFunctionXmlFileName = "kateki_app_functions",
)
abstract class BaseKatekiAppFunctionService : AppFunctionService() {
    private val functions: KatekiAppFunctions
        get() = overrideFunctions ?: (applicationContext as KatekiApplication).graph.appFunctions

    /**
     * Returns today's remaining calories and macronutrients (protein, carbs, and fat in grams)
     * from Kateki, computed as today's target minus today's ready logged meals.
     *
     * @return Today's remaining calorie and macronutrient budget alongside consumed and target totals.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true, isEnabled = false)
    suspend fun getRemainingMacros(): RemainingMacrosResult = functions.getRemainingMacros()

    /**
     * Returns today's complete nutrition summary from Kateki, including consumed, target, and
     * remaining calories and macros, day type, active diet phase if any, and all meals logged today.
     *
     * @return Today's nutrition summary and chronological meal list.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true, isEnabled = false)
    suspend fun getTodaySummary(): TodaySummaryResult = functions.getTodaySummary()

    /**
     * Logs a meal to today's food diary in Kateki from a natural-language description such as
     * "200g Greek yogurt with honey and almonds" or "chicken Caesar salad". Kateki estimates its
     * calories and macros using the user's configured AI provider, or queues it offline when no
     * network is available.
     *
     * @param description Natural-language description of the food or meal eaten, including rough
     *   quantities when known.
     * @return The logged meal's ID, status ("review", "queued", or "error"), estimated calories and
     *   macros when ready, and today's updated remaining calories.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true, isEnabled = false)
    suspend fun quickLogMeal(description: String): QuickLogMealResult = functions.quickLogMeal(description)

    internal companion object {
        @VisibleForTesting
        @Volatile
        internal var overrideFunctions: KatekiAppFunctions? = null
    }
}
