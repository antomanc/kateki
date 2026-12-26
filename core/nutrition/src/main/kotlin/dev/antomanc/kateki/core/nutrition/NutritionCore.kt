package dev.antomanc.kateki.core.nutrition

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MIN_FOOD_TYPO_LENGTH
import dev.antomanc.kateki.core.model.MacroCatalog
import dev.antomanc.kateki.core.model.MacroFocus
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.allows
import dev.antomanc.kateki.core.model.isFoodTypo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.Normalizer

/**
 * Read-only search over `nutrition_core.db` (SPEC §4.2), on the bundled SQLite, which ships
 * FTS5 on every device. [databasePath] runs once, on the IO dispatcher, before the first query:
 * on Android it copies the asset out of the APK.
 */
class NutritionCore(
    private val databasePath: suspend () -> String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FoodSearch,
    MacroCatalog,
    AutoCloseable {
    private val mutex = Mutex()
    private var connection: SQLiteConnection? = null

    // The asset is immutable for this connection. The same mutex protects the access order and SQLite.
    private val recent = LinkedHashMap<SearchKey, List<FoodCandidate>>(CACHE_SIZE, 0.75f, true)

    private data class SearchKey(
        val query: String,
        val diet: DietaryProfile,
        val state: WeightState?,
        val limit: Int,
    )

    override suspend fun search(
        queries: List<String>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
    ): Map<String, List<FoodCandidate>> =
        withConnection { db ->
            val keys = queries.associateWith { SearchKey(it.trim().lowercase(), diet, weightStateHint, limit) }
            val hits = keys.values.associateWith { recent[it] }
            val ranked =
                hits.filterValues { it == null }.keys.associateWith { key ->
                    val (matches, terms) = db.matches(key.query)
                    FoodRanking.rank(matches, diet, weightStateHint, limit, terms)
                }
            val micros =
                db.micronutrients(
                    ranked.values
                        .flatten()
                        .map { it.id }
                        .distinct(),
                )
            val fresh =
                ranked.mapValues { (key, candidates) ->
                    val rows = candidates.map { it.withMicronutrients(micros) }
                    if (rows.size <= MAX_CACHED_ROWS && key.query.length <= MAX_CACHED_CHARS) {
                        recent[key] = rows
                        if (recent.size > CACHE_SIZE) recent.remove(recent.keys.first())
                    }
                    rows
                }
            keys.mapValues { (_, key) -> hits[key] ?: fresh.getValue(key) }
        }

    override suspend fun spellingSuggestion(word: String): String? {
        if (word.length < MIN_FOOD_TYPO_LENGTH || !word.all(Char::isLetter)) return null
        val term = normalizeKey(word)
        return withConnection { db ->
            // Virtual view of FTS terms, no additional index or persistent writes. Keep the first two letters fixed.
            db.prepare("CREATE VIRTUAL TABLE IF NOT EXISTS temp.vocab USING fts5vocab(main, foods_fts, 'row')").use { it.step() }
            val prefix = term.take(2)
            db.prepare("SELECT term FROM temp.vocab WHERE term >= ? AND term < ?").use { rows ->
                rows.bindText(1, prefix)
                rows.bindText(2, prefix + "\uffff")
                var candidate: String? = null
                while (rows.step()) {
                    val token = rows.getText(0)
                    if (token.startsWith(term)) return@withConnection null
                    if (!isFoodTypo(term, token)) continue
                    if (candidate != null) return@withConnection null
                    candidate = token
                }
                candidate
            }
        }
    }

    override suspend fun find(id: String): FoodCandidate? =
        withConnection { db ->
            db
                .prepare("SELECT $COLUMNS, 0.0 FROM foods f WHERE f.id = ?")
                .use { statement ->
                    statement.bindText(1, id)
                    if (statement.step()) statement.toMatch().candidate else null
                }?.let { it.withMicronutrients(db.micronutrients(listOf(it.id))) }
        }

    /**
     * The staples (curated rows and the hand-selected USDA foods) [diet] allows, densest
     * in [focus] per kcal first. Drinks, sweets, fats, sauces and condiments are left out, and so
     * are foods weighed raw before cooking: what is offered is eaten as it is.
     */
    override suspend fun staples(
        diet: DietaryProfile,
        focus: MacroFocus,
    ): List<FoodCandidate> =
        withConnection { db ->
            val classes = DietClass.entries.filter(diet::allows)
            val density =
                when (focus) {
                    MacroFocus.PROTEIN -> "f.protein_100g"
                    MacroFocus.CARBS -> "f.carbs_100g"
                    MacroFocus.FAT -> "f.fat_100g"
                }
            val sql = STAPLES.replace("{diet}", classes.joinToString(",") { "?" }).replace("{density}", density)
            val rows =
                db.prepare(sql).use { statement ->
                    classes.forEachIndexed { index, dietClass -> statement.bindText(index + 1, dietClass.name) }
                    buildList { while (statement.step()) add(statement.toMatch().candidate) }
                }
            val micros = db.micronutrients(rows.map { it.id })
            rows.map { it.withMicronutrients(micros) }
        }

    /** The diet class of each of [keys] that is a row here; others (barcodes, AI foods) stay unknown. */
    override suspend fun dietClasses(keys: Set<String>): Map<String, DietClass> =
        if (keys.isEmpty()) {
            emptyMap()
        } else {
            withConnection { db ->
                val sql = "SELECT id, diet_class FROM foods WHERE id IN (${keys.joinToString(",") { "?" }})"
                db.prepare(sql).use { statement ->
                    keys.forEachIndexed { index, key -> statement.bindText(index + 1, key) }
                    buildMap {
                        while (statement.step()) {
                            DietClass.entries.firstOrNull { it.name == statement.getText(1) }?.let { put(statement.getText(0), it) }
                        }
                    }
                }
            }
        }

    private fun FoodCandidate.withMicronutrients(byId: Map<String, Micronutrients>) =
        copy(micronutrientsPer100g = byId[id] ?: Micronutrients.UNKNOWN)

    /** The nutrients each food reports, read only for the candidates a search returns. */
    private fun SQLiteConnection.micronutrients(ids: List<String>): Map<String, Micronutrients> {
        if (ids.isEmpty()) return emptyMap()
        val amounts = HashMap<String, MutableMap<Nutrient, Double>>()
        prepare(NUTRIENTS + ids.joinToString(",", "(", ")") { "?" }).use { statement ->
            ids.forEachIndexed { index, id -> statement.bindText(index + 1, id) }
            while (statement.step()) {
                val nutrient = Nutrient.fromKey(statement.getText(1)) ?: continue
                amounts.getOrPut(statement.getText(0)) { mutableMapOf() }[nutrient] = statement.getDouble(2)
            }
        }
        return amounts.mapValues { Micronutrients(it.value) }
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
        kotlinx.coroutines.runBlocking {
            mutex.withLock {
                connection?.close()
                recent.clear()
                connection = null
            }
        }
    }

    private fun SQLiteConnection.matches(query: String): Pair<List<FoodMatch>, List<String>> {
        val terms = FtsQuery.terms(query)
        if (terms.isEmpty()) return emptyList<FoodMatch>() to emptyList()
        val expanded = FtsQuery.expand(terms).ifEmpty { terms }
        val pool = LinkedHashMap<String, FoodMatch>()

        fun addAll(rows: List<FoodMatch>) {
            for (row in rows) pool.putIfAbsent(row.candidate.id, row)
        }

        // Tier 1: all singularized/expanded terms (and raw terms if different).
        addAll(match(FtsQuery.all(expanded)))
        if (terms != expanded) addAll(match(FtsQuery.all(terms)))

        // Tier 2: drop state/cooking modifiers ("egg white cooked" -> "egg white", "parsley raw" -> "parsley")
        // when the strict query finds too few rows, before an OR query floods the pool with generic words.
        val core = expanded.filterNot(FtsQuery::isRelaxableModifier)
        if (pool.size < MIN_POOL && core.isNotEmpty() && core != expanded) {
            addAll(match(FtsQuery.all(core)))
        }

        // Tier 3: head-first prefix relaxation (USDA queries put the main food first: "cheese cottage whole milk").
        if (pool.size < MIN_POOL && core.size > 2) {
            addAll(match(FtsQuery.all(core.take(2))))
        }
        if (pool.size < MIN_POOL && core.size >= 2) {
            addAll(match(FtsQuery.all(listOf(core.first()))))
        }

        // Tier 4 & 5: OR fallback over core terms, then category browse fallback ("legumi", "verdure", etc.).
        if (pool.isEmpty()) addAll(matchFallbacks(core, expanded, terms))
        return pool.values.toList() to expanded
    }

    private fun SQLiteConnection.matchFallbacks(
        core: List<String>,
        expanded: List<String>,
        terms: List<String>,
    ): List<FoodMatch> {
        val fallbackTerms = core.ifEmpty { expanded }
        val orRows = if (fallbackTerms.size > 1) match(FtsQuery.any(fallbackTerms)) else emptyList()
        if (orRows.isNotEmpty()) return orRows
        val categories = categoryMatches(core).ifEmpty { categoryMatches(terms) }
        return if (categories.isNotEmpty()) matchCategories(categories) else emptyList()
    }

    private fun SQLiteConnection.matchCategories(categories: List<String>): List<FoodMatch> {
        val placeholders = categories.joinToString(",") { "?" }
        val sql =
            "SELECT $COLUMNS, 0.0 AS score FROM foods f WHERE f.category IN ($placeholders) " +
                "ORDER BY CASE WHEN f.source = 'CURATED' THEN 0 WHEN f.staple = 1 THEN 1 ELSE 2 END, " +
                "f.id LIMIT $CATEGORY_POOL_LIMIT"
        return prepare(sql).use { statement ->
            categories.forEachIndexed { index, category -> statement.bindText(index + 1, category) }
            buildList { while (statement.step()) add(statement.toMatch()) }
        }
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
                icon = if (isNull(12)) null else getText(12),
                translated = !isNull(2) && getLong(13) == 0L,
                aliasesIt = getText(14).takeIf { it.isNotEmpty() }?.split('|').orEmpty(),
            )
        return FoodMatch(candidate, relevance = -getDouble(SCORE_COLUMN))
    }

    private companion object {
        const val SCORE_COLUMN = 15
        const val MIN_POOL = 6
        const val CATEGORY_POOL_LIMIT = 120
        const val CACHE_SIZE = 48
        const val MAX_CACHED_ROWS = 30
        const val MAX_CACHED_CHARS = 160

        private val COMBINING_MARKS = Regex("\\p{M}+")

        private val CATEGORY_ALIASES: Map<String, List<String>> =
            mapOf(
                "legumi" to listOf("Legumes", "Legumes and Legume Products"),
                "legume" to listOf("Legumes", "Legumes and Legume Products"),
                "legumes" to listOf("Legumes", "Legumes and Legume Products"),
                "legumbre" to listOf("Legumes", "Legumes and Legume Products"),
                "legumbres" to listOf("Legumes", "Legumes and Legume Products"),
                "legumineuse" to listOf("Legumes", "Legumes and Legume Products"),
                "legumineuses" to listOf("Legumes", "Legumes and Legume Products"),
                "leguminosa" to listOf("Legumes", "Legumes and Legume Products"),
                "leguminosas" to listOf("Legumes", "Legumes and Legume Products"),
                "hulsenfrucht" to listOf("Legumes", "Legumes and Legume Products"),
                "hulsenfruchte" to listOf("Legumes", "Legumes and Legume Products"),
                "verdure" to listOf("Vegetables and Vegetable Products"),
                "verdura" to listOf("Vegetables and Vegetable Products"),
                "ortaggi" to listOf("Vegetables and Vegetable Products"),
                "ortaggio" to listOf("Vegetables and Vegetable Products"),
                "vegetable" to listOf("Vegetables and Vegetable Products"),
                "vegetables" to listOf("Vegetables and Vegetable Products"),
                "veggie" to listOf("Vegetables and Vegetable Products"),
                "veggies" to listOf("Vegetables and Vegetable Products"),
                "gemuse" to listOf("Vegetables and Vegetable Products"),
                "frutta" to listOf("Fruits and Fruit Juices"),
                "fruit" to listOf("Fruits and Fruit Juices"),
                "fruits" to listOf("Fruits and Fruit Juices"),
                "fruta" to listOf("Fruits and Fruit Juices"),
                "obst" to listOf("Fruits and Fruit Juices"),
                "pesce" to listOf("Finfish and Shellfish Products"),
                "pesci" to listOf("Finfish and Shellfish Products"),
                "fish" to listOf("Finfish and Shellfish Products"),
                "seafood" to listOf("Finfish and Shellfish Products"),
                "pescado" to listOf("Finfish and Shellfish Products"),
                "poisson" to listOf("Finfish and Shellfish Products"),
                "fisch" to listOf("Finfish and Shellfish Products"),
                "latticini" to listOf("Dairy and Egg Products"),
                "dairy" to listOf("Dairy and Egg Products"),
                "lacteo" to listOf("Dairy and Egg Products"),
                "lacteos" to listOf("Dairy and Egg Products"),
                "cereali" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "cereale" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "grain" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "grains" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "cereal" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "cereals" to listOf("Cereal Grains and Pasta", "Breakfast Cereals"),
                "noci" to listOf("Nut and Seed Products"),
                "semi" to listOf("Nut and Seed Products"),
                "nut" to listOf("Nut and Seed Products"),
                "nuts" to listOf("Nut and Seed Products"),
                "seed" to listOf("Nut and Seed Products"),
                "seeds" to listOf("Nut and Seed Products"),
                "carne" to listOf("Beef Products", "Pork Products", "Poultry Products", "Lamb, Veal, and Game Products"),
                "meat" to listOf("Beef Products", "Pork Products", "Poultry Products", "Lamb, Veal, and Game Products"),
                "pollame" to listOf("Poultry Products"),
                "poultry" to listOf("Poultry Products"),
                "soia" to listOf("Soy products", "Plant proteins", "Plant drinks"),
                "oli" to listOf("Fats and Oils"),
                "oil" to listOf("Fats and Oils"),
                "oils" to listOf("Fats and Oils"),
                "grassi" to listOf("Fats and Oils"),
                "dolci" to listOf("Sweets"),
                "sweet" to listOf("Sweets"),
                "sweets" to listOf("Sweets"),
                "snack" to listOf("Snacks"),
                "snacks" to listOf("Snacks"),
                "bevande" to listOf("Beverages", "Plant drinks"),
                "drink" to listOf("Beverages", "Plant drinks"),
                "drinks" to listOf("Beverages", "Plant drinks"),
            )

        private fun normalizeKey(token: String): String =
            COMBINING_MARKS.replace(Normalizer.normalize(token.lowercase(), Normalizer.Form.NFD), "")

        private fun categoryMatches(terms: List<String>): List<String> {
            if (terms.isEmpty()) return emptyList()
            val normalized = terms.map(::normalizeKey)
            val joined = normalized.joinToString(" ")
            return when {
                joined == "frutta secca" || joined == "frutos secos" || joined == "fruto seco" -> {
                    listOf("Nut and Seed Products")
                }

                joined == "bevande vegetali" || joined == "latte vegetale" -> {
                    listOf("Plant drinks")
                }

                joined == "proteine vegetali" -> {
                    listOf("Plant proteins", "Soy products", "Legumes")
                }

                normalized.size == 1 -> {
                    CATEGORY_ALIASES[normalized.single()].orEmpty()
                }

                else -> {
                    emptyList()
                }
            }
        }

        const val COLUMNS =
            "f.id, f.name_en, f.name_it, f.category, f.weight_state, f.kcal_100g, f.protein_100g, " +
                "f.carbs_100g, f.fat_100g, f.yield_factor, f.diet_class, f.source, f.icon, f.staple, f.aliases_it"

        const val NUTRIENTS =
            "SELECT f.id, n.key, fn.amount FROM food_nutrients fn JOIN foods f ON f.rowid = fn.food " +
                "JOIN nutrients n ON n.code = fn.nutrient WHERE f.id IN "

        /** Staples come eaten as they are: raw only where raw is how they are eaten. */
        const val STAPLES =
            "SELECT $COLUMNS, 0.0 FROM foods f " +
                "WHERE (f.source = 'CURATED' OR f.staple = 1) AND f.diet_class IN ({diet}) " +
                "AND f.kcal_100g >= 20 " +
                "AND f.category NOT IN ('Beverages', 'Sweets', 'Spices and Herbs', 'Fats and Oils', 'Sauces') " +
                "AND (f.weight_state != 'RAW' OR f.category IN " +
                "('Fruits and Fruit Juices', 'Vegetables and Vegetable Products', 'Nut and Seed Products')) " +
                // Garlic, lemon and nutritional yeast season a dish; nobody eats a portion of them.
                "AND f.id NOT IN ('usda_169230', 'usda_167746', 'cur_nutritional_yeast', 'cur_nutritional_yeast_fortified') " +
                "ORDER BY {density} / f.kcal_100g DESC, f.id LIMIT 40"

        /**
         * FTS5 finds the rows and [FoodRanking] orders them, so the pool is wide: bm25 alone would
         * cut "Apples, raw" from a query for "apple" in favour of shorter composite names.
         */
        const val SEARCH =
            "SELECT $COLUMNS, bm25(foods_fts, 2.0, 1.0, 0.7) AS score FROM foods_fts " +
                "JOIN foods f ON f.rowid = foods_fts.rowid WHERE foods_fts MATCH ? ORDER BY score LIMIT 400"
    }
}
