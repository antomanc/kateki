package dev.antomanc.kateki.core.nutrition

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Read-only search over `nutrition_core.db` (SPEC §4.2), on the bundled SQLite, which ships
 * FTS5 on every device. [databasePath] runs once, on the IO dispatcher, before the first query:
 * on Android it copies the asset out of the APK.
 */
class NutritionCore(
    private val databasePath: suspend () -> String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FoodSearch,
    AutoCloseable {
    private val mutex = Mutex()
    private var connection: SQLiteConnection? = null

    override suspend fun search(
        queries: List<String>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
    ): Map<String, List<FoodCandidate>> =
        withConnection { db ->
            queries.associateWith { query ->
                val (matches, terms) = db.matches(query)
                FoodRanking.rank(matches, diet, weightStateHint, limit, terms)
            }
        }

    override suspend fun find(id: String): FoodCandidate? =
        withConnection { db ->
            db.prepare("SELECT $COLUMNS, 0.0 FROM foods f WHERE f.id = ?").use { statement ->
                statement.bindText(1, id)
                if (statement.step()) statement.toMatch().candidate else null
            }
        }

    /** One connection, opened lazily; SQLite connections are not safe to share across threads. */
    private suspend fun <T> withConnection(block: (SQLiteConnection) -> T): T =
        withContext(dispatcher) {
            mutex.withLock {
                val db = connection ?: BundledSQLiteDriver().open(databasePath(), SQLITE_OPEN_READONLY).also { connection = it }
                block(db)
            }
        }

    override fun close() {
        connection?.close()
        connection = null
    }

    private fun SQLiteConnection.matches(query: String): Pair<List<FoodMatch>, List<String>> {
        val terms = FtsQuery.terms(query)
        if (terms.isEmpty()) return emptyList<FoodMatch>() to emptyList()
        val precise = match(FtsQuery.all(terms))
        if (precise.isNotEmpty()) return precise to terms
        val expanded = FtsQuery.expand(terms)
        if (expanded != terms && expanded.isNotEmpty()) {
            val expandedPrecise = match(FtsQuery.all(expanded))
            if (expandedPrecise.isNotEmpty()) return expandedPrecise to expanded
            if (expanded.size > 1) {
                val expandedAny = match(FtsQuery.any(expanded))
                if (expandedAny.isNotEmpty()) return expandedAny to expanded
            }
        }
        val fallback = if (terms.size > 1) match(FtsQuery.any(terms)) else emptyList()
        return fallback to terms
    }

    private fun SQLiteConnection.match(expression: String): List<FoodMatch> =
        prepare(SEARCH).use { statement ->
            statement.bindText(1, expression)
            buildList { while (statement.step()) add(statement.toMatch()) }
        }

    private fun SQLiteStatement.toMatch(): FoodMatch {
        val candidate =
            FoodCandidate(
                id = getText(0),
                nameEn = getText(1),
                nameIt = if (isNull(2)) null else getText(2),
                category = getText(3),
                weightState = WeightState.valueOf(getText(4)),
                per100g = Nutrients(getDouble(5), getDouble(6), getDouble(7), getDouble(8)),
                yieldFactor = if (isNull(9)) null else getDouble(9),
                dietClass = DietClass.valueOf(getText(10)),
                source = NutritionSource.valueOf(getText(11)),
                fiberPer100g = if (isNull(12)) null else getDouble(12),
            )
        return FoodMatch(candidate, relevance = -getDouble(SCORE_COLUMN))
    }

    private companion object {
        const val SCORE_COLUMN = 13

        const val COLUMNS =
            "f.id, f.name_en, f.name_it, f.category, f.weight_state, f.kcal_100g, f.protein_100g, " +
                "f.carbs_100g, f.fat_100g, f.yield_factor, f.diet_class, f.source, f.fiber_100g"

        /**
         * FTS5 finds the rows and [FoodRanking] orders them, so the pool is wide: bm25 alone would
         * cut "Apples, raw" from a query for "apple" in favour of shorter composite names.
         */
        const val SEARCH =
            "SELECT $COLUMNS, bm25(foods_fts, 2.0, 1.0) AS score FROM foods_fts " +
                "JOIN foods f ON f.rowid = foods_fts.rowid WHERE foods_fts MATCH ? ORDER BY score LIMIT 400"
    }
}
