package dev.antomanc.kateki.core.nutrition.off

import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodIconResolver
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** A packaged product, with its declared serving when the label has one. */
data class BrandedProduct(
    val food: FoodCandidate,
    val servingGrams: Double?,
)

/** One packaged product by its barcode (SPEC §5.1 fast path: no model call). */
fun interface BarcodeLookup {
    suspend fun product(barcode: String): ProductLookup
}

/** Keeps a product under its barcode, so the next scan of it needs no network. */
fun interface ProductCache {
    suspend fun cacheProduct(
        barcode: String,
        product: BrandedProduct,
    )

    companion object {
        /**
         * The category of a product read from its own label, not from Open Food Facts: the cache
         * keeps such a row when Open Food Facts does not know the code, and drops any other expired one.
         */
        const val LABEL_CATEGORY = "Label"
    }
}

sealed interface ProductLookup {
    data class Found(
        val product: BrandedProduct,
    ) : ProductLookup

    /** Unknown barcode, or a product without complete nutrition facts. */
    data object NotFound : ProductLookup

    /** Network down, timeout, rate limit or server error. */
    data object Unavailable : ProductLookup
}

/**
 * Read-only Open Food Facts (SPEC §5.1): one product by barcode from the product API, and
 * full-text search by name or brand from Search-a-licious, most scanned first. Only products
 * with energy and all three macros per 100 g are returned. Values are as sold (`AS_SERVED`).
 */
class OpenFoodFacts(
    private val http: HttpClient,
    private val productHost: String = PRODUCT_HOST,
    private val searchHost: String = SEARCH_HOST,
) : BrandedFoodSearch,
    BarcodeLookup {
    override suspend fun product(barcode: String): ProductLookup {
        val code = barcode.filter(Char::isDigit)
        if (code.length !in BARCODE_LENGTHS) return ProductLookup.NotFound
        val body = get("$productHost/api/v2/product/$code", "fields" to PRODUCT_FIELDS) ?: return ProductLookup.Unavailable
        if (body.int("status") != 1) return ProductLookup.NotFound
        val product = (body["product"] as? JsonObject)?.let(::product) ?: return ProductLookup.NotFound
        return ProductLookup.Found(product)
    }

    /** Empty when nothing matches or the service is unreachable: the engine then estimates. */
    override suspend fun search(query: String): List<FoodCandidate> {
        val body =
            get(
                "$searchHost/search",
                "q" to query,
                "sort_by" to "-unique_scans_n",
                "page_size" to SEARCH_PAGE.toString(),
                "fields" to PRODUCT_FIELDS,
            ) ?: return emptyList()
        return (body["hits"] as? JsonArray)
            .orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::product)?.food }
            .take(SEARCH_RESULTS)
    }

    /** The parsed body of a successful call, or null when the service cannot answer now. */
    private suspend fun get(
        url: String,
        vararg parameters: Pair<String, String>,
    ): JsonObject? =
        try {
            val response = http.get(url) { parameters.forEach { (name, value) -> parameter(name, value) } }
            if (response.status.isSuccess()) Json.parseToJsonElement(response.bodyAsText()).jsonObject else null
        } catch (_: IOException) {
            null
        } catch (_: HttpRequestTimeoutException) {
            null
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            // Not a JSON object: an HTML error page from a proxy or the CDN.
            null
        }

    private fun product(json: JsonObject): BrandedProduct? {
        val code = json.string("code") ?: return null
        val nutriments = json["nutriments"] as? JsonObject ?: return null
        val kcal = nutriments.double("energy-kcal_100g") ?: return null
        val protein = nutriments.double("proteins_100g") ?: return null
        val carbs = nutriments.double("carbohydrates_100g") ?: return null
        val fat = nutriments.double("fat_100g") ?: return null
        if (!plausiblePer100g(kcal, protein, carbs, fat)) return null
        val name = json.string("product_name_en") ?: json.string("product_name") ?: return null
        val brand = brandOf(json["brands"])
        val categoryTags =
            (json["categories_tags"] as? JsonArray)
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return BrandedProduct(
            food =
                FoodCandidate(
                    id = "off_$code",
                    nameEn = withBrand(name, brand),
                    nameIt = json.string("product_name_it")?.let { withBrand(it, brand) },
                    category = "Packaged",
                    weightState = WeightState.AS_SERVED,
                    per100g = Nutrients(kcal, protein, carbs, fat),
                    yieldFactor = null,
                    dietClass = dietClassOf(json["ingredients_analysis_tags"]),
                    source = NutritionSource.OFF,
                    micronutrientsPer100g = OffNutrients.of(nutriments),
                    icon = FoodIconResolver.resolve(name = name, offTags = categoryTags).id,
                ),
            servingGrams = json.double("serving_quantity")?.takeIf { it > 0 && json.string("serving_quantity_unit") in GRAM_UNITS },
        )
    }

    private fun plausiblePer100g(
        kcal: Double,
        protein: Double,
        carbs: Double,
        fat: Double,
    ): Boolean {
        val values = doubleArrayOf(kcal, protein, carbs, fat)
        if (values.any { !it.isFinite() || it < 0.0 }) return false
        return kcal <= MAX_KCAL_PER_100G && (protein + carbs + fat) <= MAX_MACRO_SUM_PER_100G
    }

    private fun withBrand(
        name: String,
        brand: String?,
    ): String = if (brand == null || name.contains(brand, ignoreCase = true)) name else "$name · $brand"

    /** The product API sends "Ferrero, Nutella"; Search-a-licious sends tags like "xx:ferrero". */
    private fun brandOf(element: JsonElement?): String? {
        val first =
            when (element) {
                is JsonArray -> (element.firstOrNull() as? JsonPrimitive)?.contentOrNull
                is JsonPrimitive -> element.contentOrNull?.substringBefore(',')
                else -> null
            }
        return first?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** From the ingredient analysis; an unanalysed product is assumed to contain anything. */
    private fun dietClassOf(element: JsonElement?): DietClass {
        val tags = (element as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return when {
            "en:vegan" in tags -> DietClass.PLANT
            "en:vegetarian" in tags -> DietClass.VEGETARIAN
            else -> DietClass.OMNIVORE
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.let {
            it.doubleOrNull
                ?: it.contentOrNull?.toDoubleOrNull()
        }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    companion object {
        const val PRODUCT_HOST = "https://world.openfoodfacts.org"
        const val SEARCH_HOST = "https://search.openfoodfacts.org"
        private const val PRODUCT_FIELDS =
            "code,product_name,product_name_it,product_name_en,brands,nutriments,serving_quantity,serving_quantity_unit,ingredients_analysis_tags,categories_tags"
        private const val SEARCH_PAGE = 10
        private const val SEARCH_RESULTS = 5
        private const val MAX_KCAL_PER_100G = 950.0
        private const val MAX_MACRO_SUM_PER_100G = 105.0
        private const val CONNECT_MS = 8_000L
        private const val REQUEST_MS = 15_000L
        private val BARCODE_LENGTHS = setOf(8, 12, 13, 14)
        private val GRAM_UNITS = setOf("g", null)

        /** OFF asks every app to name itself in the User-Agent. */
        fun httpClient(
            engine: HttpClientEngine,
            userAgent: String,
        ): HttpClient =
            HttpClient(engine) {
                expectSuccess = false
                install(HttpTimeout) {
                    connectTimeoutMillis = CONNECT_MS
                    requestTimeoutMillis = REQUEST_MS
                }
                defaultRequest { headers.append(HttpHeaders.UserAgent, userAgent) }
            }
    }
}
