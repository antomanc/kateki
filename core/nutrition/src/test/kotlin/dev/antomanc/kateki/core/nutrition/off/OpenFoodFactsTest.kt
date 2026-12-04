package dev.antomanc.kateki.core.nutrition.off

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OpenFoodFactsTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun off(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = OpenFoodFacts(
        OpenFoodFacts.httpClient(
            MockEngine { request ->
                requests += request
                respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
            },
            userAgent = "Kateki/test",
        ),
    )

    @Test
    fun `a barcode finds the product with its serving`() =
        runTest {
            val lookup =
                off(
                    """
                    {"code":"5201054015667","status":1,"product":{"code":"5201054015667","product_name":"Fage Total",
                    "product_name_it":"Yogurt greco Fage Total","brands":"Fage","serving_quantity":170,"serving_quantity_unit":"g",
                    "ingredients_analysis_tags":["en:non-vegan","en:vegetarian"],
                    "nutriments":{"energy-kcal_100g":54,"proteins_100g":10.3,"carbohydrates_100g":3,"fat_100g":0}}}
                    """.trimIndent(),
                ).product("5201054015667")

            val found = (lookup as ProductLookup.Found).product
            assertThat(found.servingGrams).isEqualTo(170.0)
            assertThat(found.food.nameEn).isEqualTo("Fage Total")
            assertThat(found.food.nameIt).isEqualTo("Yogurt greco Fage Total")
            assertThat(found.food.per100g).isEqualTo(Nutrients(54.0, 10.3, 3.0, 0.0))
            assertThat(found.food.weightState).isEqualTo(WeightState.AS_SERVED)
            assertThat(found.food.source).isEqualTo(NutritionSource.OFF)
            assertThat(found.food.dietClass).isEqualTo(DietClass.VEGETARIAN)
            val request = requests.single()
            assertThat(request.url.encodedPath).isEqualTo("/api/v2/product/5201054015667")
            assertThat(request.headers[HttpHeaders.UserAgent]).isEqualTo("Kateki/test")
        }

    @Test
    fun `unknown codes and products without nutrition facts are not found`() =
        runTest {
            assertThat(off("""{"code":"00000000","status":0}""").product("00000000")).isEqualTo(ProductLookup.NotFound)
            assertThat(
                off("""{"status":1,"product":{"code":"80177173","product_name":"Nutella","nutriments":{"energy-kcal_100g":539}}}""")
                    .product("80177173"),
            ).isEqualTo(ProductLookup.NotFound)
            assertThat(off("{}").product("abc")).isEqualTo(ProductLookup.NotFound)
        }

    @Test
    fun `a failing service is unavailable, not unknown`() =
        runTest {
            assertThat(off("<html>busy</html>", HttpStatusCode.ServiceUnavailable).product("80177173")).isEqualTo(ProductLookup.Unavailable)
            assertThat(off("<html>oops</html>").product("80177173")).isEqualTo(ProductLookup.Unavailable)
        }

    @Test
    fun `search returns complete products, most scanned first, with the brand`() =
        runTest {
            val found =
                off(
                    """
                    {"hits":[
                     {"code":"80177173","product_name":"Nutella","brands":["xx:Ferrero"],"ingredients_analysis_tags":["en:non-vegan"],
                      "nutriments":{"energy-kcal_100g":539.0,"proteins_100g":6.3,"carbohydrates_100g":57.5,"fat_100g":30.9}},
                     {"code":"00000024","product_name":"Croccante","brands":["xx:nutella"],"nutriments":{"proteins_100g":75}}
                    ]}
                    """.trimIndent(),
                ).search("nutella")

            assertThat(found.map { it.nameEn }).containsExactly("Nutella · Ferrero")
            assertThat(requests.single().url.parameters["sort_by"]).isEqualTo("-unique_scans_n")
            assertThat(off("{}", HttpStatusCode.TooManyRequests).search("nutella")).isEmpty()
        }
}
