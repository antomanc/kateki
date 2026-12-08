package dev.antomanc.kateki.core.data.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductCache
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class CachedBarcodeLookupTest {
    private val database = KatekiDatabase.inMemory()
    private val start = Instant.parse("2026-12-04T12:00:00Z")
    private var now = start
    private val clock =
        object : Clock() {
            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: java.time.ZoneId?) = this

            override fun instant(): Instant = now
        }

    private val sample =
        BrandedProduct(
            food =
                FoodCandidate(
                    id = "off_8001234567890",
                    nameEn = "Soy Yogurt · Alpro",
                    nameIt = "Yogurt di soia · Alpro",
                    category = "Packaged",
                    weightState = WeightState.AS_SERVED,
                    per100g = Nutrients(50.0, 4.0, 2.1, 2.3),
                    yieldFactor = null,
                    dietClass = DietClass.PLANT,
                    source = NutritionSource.OFF,
                    micronutrientsPer100g = Micronutrients(mapOf(Nutrient.FIBER to 1.0, Nutrient.CALCIUM to 120.0)),
                ),
            servingGrams = 125.0,
        )

    @After
    fun close() = database.close()

    @Test
    fun `second scan resolves from Room cache with zero network calls and falls back when offline`() =
        runTest {
            var remoteCalls = 0
            var remoteResult: ProductLookup = ProductLookup.Found(sample)
            val remote =
                BarcodeLookup {
                    remoteCalls++
                    remoteResult
                }
            val cached = CachedBarcodeLookup(remote, database, clock, ttl = Duration.ofDays(7))

            val first = cached.product("8001234567890")
            assertThat(first).isEqualTo(ProductLookup.Found(sample))
            assertThat(remoteCalls).isEqualTo(1)

            // Fresh hit: remote is not called again.
            val second = cached.product("8001234567890")
            assertThat(second).isEqualTo(ProductLookup.Found(sample))
            assertThat(remoteCalls).isEqualTo(1)

            // After TTL expires while offline: returns stale cached product rather than failing.
            now = start.plus(Duration.ofDays(10))
            remoteResult = ProductLookup.Unavailable
            val offlineFallback = cached.product("8001234567890")
            assertThat(offlineFallback).isEqualTo(ProductLookup.Found(sample))
            assertThat(remoteCalls).isEqualTo(2)
        }

    @Test
    fun `a product read from its label resolves locally and outlives the cache's freshness`() =
        runTest {
            var remoteCalls = 0
            val remote =
                BarcodeLookup {
                    remoteCalls++
                    ProductLookup.NotFound
                }
            val cached = CachedBarcodeLookup(remote, database, clock, ttl = Duration.ofDays(7))
            val label = sample.copy(food = sample.food.copy(category = ProductCache.LABEL_CATEGORY))
            assertThat(cached.product("8001234567890")).isEqualTo(ProductLookup.NotFound)

            cached.cacheProduct("8001234567890", label)
            assertThat(cached.product("8001234567890")).isEqualTo(ProductLookup.Found(label))
            assertThat(remoteCalls).isEqualTo(1)

            // Open Food Facts still does not know it once the entry is stale: the label's values stay.
            now = start.plus(Duration.ofDays(40))
            assertThat(cached.product("8001234567890")).isEqualTo(ProductLookup.Found(label))
            assertThat(remoteCalls).isEqualTo(2)
        }

    @Test
    fun `an Open Food Facts product it no longer knows is dropped once stale`() =
        runTest {
            var remoteResult: ProductLookup = ProductLookup.Found(sample)
            val cached = CachedBarcodeLookup({ remoteResult }, database, clock, ttl = Duration.ofDays(7))
            assertThat(cached.product("8001234567890")).isEqualTo(ProductLookup.Found(sample))

            now = start.plus(Duration.ofDays(10))
            remoteResult = ProductLookup.NotFound

            assertThat(cached.product("8001234567890")).isEqualTo(ProductLookup.NotFound)
        }
}
