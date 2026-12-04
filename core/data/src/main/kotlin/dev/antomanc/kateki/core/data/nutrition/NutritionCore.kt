package dev.antomanc.kateki.core.data.nutrition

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
            queries.associateWith { query -> FoodRanking.rank(db.matches(query), diet, weightStateHint, limit) }
        }

    /** Finds one row by id, e.g. to re-ground an item from memory. */
    suspend fun find(id: String): FoodCandidate? =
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

    private fun SQLiteConnection.matches(query: String): List<FoodMatch> {
        val terms = FtsQuery.terms(query)
        if (terms.isEmpty()) return emptyList()
        val precise = match(FtsQuery.all(terms))
        return precise.ifEmpty { if (terms.size > 1) match(FtsQuery.any(terms)) else precise }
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
            )
        return FoodMatch(candidate, relevance = -getDouble(SCORE_COLUMN))
    }

    private companion object {
        const val SCORE_COLUMN = 12

        const val COLUMNS =
            "f.id, f.name_en, f.name_it, f.category, f.weight_state, f.kcal_100g, f.protein_100g, " +
                "f.carbs_100g, f.fat_100g, f.yield_factor, f.diet_class, f.source"

        /** Italian names weigh more than English ones: the overlay names are the curated ones. */
        const val SEARCH =
            "SELECT $COLUMNS, bm25(foods_fts, 2.0, 1.0) AS score FROM foods_fts " +
                "JOIN foods f ON f.rowid = foods_fts.rowid WHERE foods_fts MATCH ? ORDER BY score LIMIT 60"
    }
}
