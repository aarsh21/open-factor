package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Everyday foods are ready a moment before the packets, and a search may be asked in between. */
class FoodResultsTest {
    private val words = FoodWords("")
    private val rajma = Food("of:rajma", "Rajma masala", Nutrients(List(Nutrient.entries.size) { 5.0 }), kind = FoodKind.TABLE)
    private val biscuit = Food("off:8901063139329", "Bourbon", Nutrients(List(Nutrient.entries.size) { 5.0 }), kind = FoodKind.PACKAGED, brand = "Britannia", barcode = "8901063139329")
    private val early = FoodLibrary(listOf(rajma), words)
    private val whole = early.withPackaged(FoodCatalog.mergePacks(emptyList(), listOf(biscuit)))

    private fun ask(text: String, library: FoodLibrary) =
        foodResults(text, FoodSearchIndex(emptyList(), words), library, FoodFinder(NutritionLog(), library), emptyMap())

    @Test fun aPackIsNotCalledUnknownBeforeThePacksAreRead() {
        assertNull(ask(biscuit.barcode, early))
        assertNull(ask("bourbon", early))
        assertEquals(listOf(biscuit), ask(biscuit.barcode, whole)!!.packaged)
        assertEquals(listOf(biscuit), ask("bourbon", whole)!!.packaged)
    }

    @Test fun everydayFoodsDoNotWaitForThePacks() = assertEquals(listOf(rajma), ask("rajma", early)!!.everyday)

    @Test fun onceEveryPackWasAskedTheAnswerIsPlain() {
        assertTrue(ask("8907003120464", whole)!!.isEmpty)
        assertTrue(ask("zzqx", whole)!!.isEmpty)
    }

    @Test fun failureAfterEverydayFoodsIsTerminalAndKeepsThoseFoods() {
        val loading = FoodLibraryLoad.LoadingPacks(early)
        val failed = FoodLibraryLoad.Failed(loading.library)
        assertTrue(!loading.settled && failed.settled)
        assertEquals(rajma, failed.library?.find(rajma.id))
        assertTrue(FoodLibraryLoad.Failed(null).settled)
        assertTrue(FoodLibraryLoad.Ready(whole).settled)
    }
}
