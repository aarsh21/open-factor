package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodBoundaryTest {
    private val label = LabelDraft("Bar").with(Nutrient.KCAL, "120").with(Nutrient.PROTEIN, "4")
        .with(Nutrient.CARBS, "17").with(Nutrient.FAT, "4")
    private val salt = Nutrients.of(0.0, 0.0, 0.0, 0.0, null, null, null, 39000.0)

    @Test fun aLongSearchIsNotASavableName() {
        val name = "a".repeat(MAX_FOOD_NAME + 1)
        assertFalse(label.copy(name = name).ready)
        assertTrue(RecipeDraft(name, listOf(RecipeItem(null, "Salt", salt, 1.0)), 1.0).problem != null)
    }

    @Test fun extremeLabelConversionIsAFormError() {
        val tiny = label.copy(perServing = true, servingGrams = "0.01").with(Nutrient.SODIUM, "110")
        assertTrue(tiny.impossible != null)
        assertFalse(tiny.ready)
    }

    @Test fun extremeServingIsNotOffered() {
        assertFalse(FoodAmount(Food("salt", "Salt", salt), gramMeasure(false), 3000.0).valid)
    }

    @Test fun extremeRecipeIsAFormError() {
        val recipe = RecipeDraft("Brine", listOf(RecipeItem(null, "Salt", salt, 3000.0)), 1.0)
        assertNull(recipe.total())
        assertTrue(recipe.problem != null)
    }

    @Test fun anUnknownTraceIsStillUnknown() {
        val base = RecipeItem(null, "Base", Nutrients.Zero, 99.0)
        val mix = RecipeItem(null, "Mix", Nutrients.of(10.0, 0.0, 0.0, 0.0), 1.0)
        assertNull(FoodRecipe(listOf(base, mix), 100.0).per100g()[Nutrient.SODIUM])
    }

    @Test fun explicitZeroIsNotALegacyPlaceholder() {
        val zero = FoodServing.quick("", Nutrients(listOf(300.0, 0.0) + List(8) { null }))
        assertEquals(0.0, zero.known(Nutrient.PROTEIN))
        val legacy = FoodServing.quick("", Nutrients.of(300.0, 0.0, 0.0, 0.0))
        assertNull(legacy.known(Nutrient.PROTEIN))
        assertTrue(NutrientTotals(listOf(legacy)).missing(Nutrient.PROTEIN))
        assertFalse(NutrientTotals(listOf(zero)).missing(Nutrient.PROTEIN))
    }

    @Test fun caloriesAloneSurviveStorageAndRecipes() {
        val draft = LabelDraft("Bar").with(Nutrient.KCAL, "300")
        assertTrue(draft.ready)
        assertNull(draft.doubtful)
        val food = draft.build("mine", null)
        val item = RecipeItem(food.id, food.name, food.per100g, 50.0)
        val recipe = RecipeDraft("Half", listOf(item), 1.0).build("half")
        val log = NutritionLog(foods = listOf(food, recipe))
        assertEquals(log, NutritionCodec.decode(NutritionCodec.encode(log)))
        val serving = NutritionCodec.decodeServing(NutritionCodec.encodeServing(recipe.serving()))
        assertEquals(150.0, serving.nutrients.kcal, 0.0)
        assertEquals(1, NutrientTotals(listOf(serving)).unknownIn(Nutrient.PROTEIN))
    }

    @Test fun onlyOneGramCanBeDisplayedAsGrams() {
        val reserved = label.copy(servingName = "g", servingGrams = "30")
        assertFalse(reserved.ready)
        val old = FoodMeasure("g", 30.0)
        assertFalse(old.isPlainWeight)
        assertTrue(gramMeasure(false).isPlainWeight)
        val food = Food("bar", "Bar", Nutrients.Zero, listOf(old))
        val weighed = food.serving(gramMeasure(false), 10.0)
        assertEquals(10.0, food.usualAmount(weighed).grams, 0.0)
        assertEquals("1 serving", food.serving().amountLabel())
    }

    @Test fun shopNumbersDoNotIdentifyBundledPacks() {
        val code = "2000000000404"
        assertTrue(Barcode.isShopOwn(code) && Barcode.isValid(code))
        assertNull(FoodTestData.packs.byBarcode[Barcode.key(code)])
    }
}
