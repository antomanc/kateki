package dev.antomanc.kateki.core.data.nutrition

import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.OffCacheDao
import dev.antomanc.kateki.core.data.db.OffCacheEntity
import dev.antomanc.kateki.core.data.db.decodeNutrients
import dev.antomanc.kateki.core.data.db.encodeNutrients
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import dev.antomanc.kateki.core.nutrition.off.ProductCache
import dev.antomanc.kateki.core.nutrition.off.ProductLookup
import java.time.Clock
import java.time.Duration

/**
 * Local Room cache around [BarcodeLookup]: fresh hits resolve in <5 ms with zero network;
 * expired hits fall back to the cached product when offline, and, when Open Food Facts does not
 * know the code, only if the product was read from its label (it is only here); an Open Food
 * Facts product it dropped stays dropped. New lookups populate the cache.
 */
class CachedBarcodeLookup(
    private val remote: BarcodeLookup,
    database: KatekiDatabase,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val ttl: Duration = DEFAULT_TTL,
) : BarcodeLookup,
    ProductCache {
    private val dao: OffCacheDao = database.offCache()

    override suspend fun product(barcode: String): ProductLookup {
        val code = barcode.filter(Char::isDigit)
        if (code.isEmpty()) return ProductLookup.NotFound
        val now = clock.millis()
        val cached = dao.find(code)
        if (cached != null && now - cached.cachedMs < ttl.toMillis()) {
            return ProductLookup.Found(cached.toProduct())
        }
        return when (val result = remote.product(code)) {
            is ProductLookup.Found -> {
                cacheProduct(code, result.product)
                result
            }

            ProductLookup.Unavailable -> {
                if (cached != null) ProductLookup.Found(cached.toProduct()) else ProductLookup.Unavailable
            }

            ProductLookup.NotFound -> {
                if (cached?.category == ProductCache.LABEL_CATEGORY) ProductLookup.Found(cached.toProduct()) else ProductLookup.NotFound
            }
        }
    }

    /** Removes expired Open Food Facts cache rows while keeping user-extracted nutrition labels. */
    suspend fun prune() {
        dao.deleteOlderThan(clock.millis() - ttl.toMillis())
    }

    /** Stores a scanned or label-extracted product locally so subsequent barcode scans are instant. */
    override suspend fun cacheProduct(
        barcode: String,
        product: BrandedProduct,
    ) {
        val code = barcode.filter(Char::isDigit)
        if (code.isEmpty()) return
        val food = product.food
        dao.upsert(
            OffCacheEntity(
                barcode = code,
                nameEn = food.nameEn,
                nameIt = food.nameIt,
                category = food.category,
                kcalPer100g = food.per100g.kcal,
                proteinPer100g = food.per100g.protein,
                carbsPer100g = food.per100g.carbs,
                fatPer100g = food.per100g.fat,
                nutrientsPer100gJson = encodeNutrients(food.micronutrientsPer100g),
                servingGrams = product.servingGrams,
                dietClass = food.dietClass,
                cachedMs = clock.millis(),
            ),
        )
    }

    private fun OffCacheEntity.toProduct() =
        BrandedProduct(
            food =
                FoodCandidate(
                    id = "off_$barcode",
                    nameEn = nameEn,
                    nameIt = nameIt,
                    category = category,
                    weightState = WeightState.AS_SERVED,
                    per100g = Nutrients(kcalPer100g, proteinPer100g, carbsPer100g, fatPer100g),
                    yieldFactor = null,
                    dietClass = dietClass,
                    source = NutritionSource.OFF,
                    micronutrientsPer100g = decodeNutrients(nutrientsPer100gJson),
                ),
            servingGrams = servingGrams,
        )

    companion object {
        val DEFAULT_TTL: Duration = Duration.ofDays(30)
    }
}
