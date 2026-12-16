package dev.antomanc.kateki.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FoodIconResolverTest {
    @Test
    fun `user override wins over explicit db icon and name`() {
        val icon =
            FoodIconResolver.resolve(
                explicitIcon = "pasta",
                foodKey = "crea_101",
                name = "Pasta di semola, cruda",
                overrides = mapOf("crea_101" to "rice"),
            )
        assertEquals(FoodIcon.RICE, icon)
    }

    @Test
    fun `explicit db icon wins over name fallback`() {
        val icon =
            FoodIconResolver.resolve(
                explicitIcon = "blueberries",
                foodKey = "usda_1",
                name = "Mystery berry mix",
            )
        assertEquals(FoodIcon.BLUEBERRIES, icon)
    }

    @Test
    fun `resolves Italian and English common foods cleanly`() {
        assertEquals(FoodIcon.PASTA, FoodIconResolver.resolve(name = "Pasta di semola, cruda"))
        assertEquals(FoodIcon.BEANS, FoodIconResolver.resolve(name = "Granulare di soia bio · KoRo"))
        assertEquals(FoodIcon.LEAFY_GREEN, FoodIconResolver.resolve(name = "Cavolo rosso, crudo"))
        assertEquals(FoodIcon.OLIVE, FoodIconResolver.resolve(name = "Olio extravergine di oliva"))
        assertEquals(FoodIcon.MILK, FoodIconResolver.resolve(name = "Bevanda di soia senza zuccheri"))
        assertEquals(FoodIcon.OAT_BOWL, FoodIconResolver.resolve(name = "Fiocchi d'avena"))
        assertEquals(FoodIcon.BLUEBERRIES, FoodIconResolver.resolve(name = "Mirtilli, crudi"))
        assertEquals(FoodIcon.CITRUS, FoodIconResolver.resolve(name = "Arance"))
        assertEquals(FoodIcon.BEER, FoodIconResolver.resolve(name = "Birra"))
    }

    @Test
    fun `uses Open Food Facts category tags before generic fallback`() {
        val icon =
            FoodIconResolver.resolve(
                name = "Brand X Mystery Pack",
                offTags = listOf("en:plant-based-beverages", "en:beverages"),
            )
        assertEquals(FoodIcon.MILK, icon)
    }

    @Test
    fun `unknown food falls back to neutral generic icon`() {
        assertEquals(FoodIcon.GENERIC, FoodIconResolver.resolve(name = "Xyzzy 9000"))
    }
}
