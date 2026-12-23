package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodAmountTest {
    private val roti = Food("of:roti", "Roti", Nutrients.of(300.0, 9.0, 55.0, 4.0), listOf(FoodMeasure("roti", 40.0), FoodMeasure("small phulka", 25.0)))
    private val dal = Food("of:dal", "Dal", Nutrients.of(100.0, 5.0, 12.0, 3.0), listOf(FoodMeasure("katori", 150.0)),
        addedFat = CookingFat.GHEE, addedFatPer100g = 3.0)

    private fun FoodAmount.presses(count: Int, up: Boolean) = generateSequence(this) { if (up) it.more() else it.less() }.take(count + 1).map { it.count }.toList()

    @Test fun countedFoodsMoveByOneAndFilledOnesByHalf() {
        assertEquals(listOf(1.0, 2.0, 3.0), FoodAmount(roti).presses(2, true))
        assertEquals(listOf(2.0, 1.0, .5, .5), FoodAmount(roti, count = 2.0).presses(3, false))
        assertEquals(listOf(.5, 1.0, 2.0), FoodAmount(roti, count = .5).presses(2, true))
        assertEquals(listOf(1.0, 1.5, 2.0), FoodAmount(dal).presses(2, true))
        assertEquals(listOf(1.0, .5, .25, .25), FoodAmount(dal).presses(3, false))
    }

    @Test fun gramsMoveInRoundStepsAndNeverReachZero() {
        val grams = gramMeasure(false)
        assertEquals(listOf(45.0, 50.0, 60.0, 70.0), FoodAmount(dal, grams, 45.0).presses(3, true))
        assertEquals(listOf(60.0, 50.0, 45.0), FoodAmount(dal, grams, 60.0).presses(2, false))
        assertEquals(listOf(5.0, 5.0), FoodAmount(dal, grams, 5.0).presses(1, false))
        assertEquals(listOf(3.0, 3.0), FoodAmount(dal, grams, 3.0).presses(1, false))
        assertEquals(130.0, FoodAmount(dal, grams, 123.0).more().count, 0.0)
        assertEquals(120.0, FoodAmount(dal, grams, 123.0).less().count, 0.0)
        assertEquals(10_000.0, FoodAmount(dal, grams, 10_000.0).more().count, 0.0)
    }

    @Test fun changingTheMeasureKeepsTheWeightWhenItReadsAsAPortion() {
        assertEquals(300.0, FoodAmount(dal, count = 2.0).measuredIn(gramMeasure(false)).count, 0.0)
        assertEquals(1.5, FoodAmount(dal, gramMeasure(false), 225.0).measuredIn(dal.defaultMeasure).count, 1e-9)
        assertEquals(1.0, FoodAmount(dal, gramMeasure(false), 170.0).measuredIn(dal.defaultMeasure).count, 0.0)
    }

    @Test fun oilStopsAtNoneAndFollowsTheAmount() {
        val amount = FoodAmount(dal)
        assertEquals(1.0, amount.recipeFat, 1e-9)
        val none = generateSequence(amount) { it.changeFat(-.5) }.take(5).last()
        assertEquals(0.0, none.fatSpoons, 1e-9)
        assertEquals(150.0 - 4.5 * 8.78, none.serving().nutrients.kcal, .01)
        assertEquals(150.0 + 4.5 * 8.78, amount.changeFat(1.0).serving().nutrients.kcal, .01)
        assertEquals("as in the recipe again", null, amount.changeFat(.5).changeFat(-.5).serving().fat)
        assertEquals("a food without known fat ignores it", 0.0, FoodAmount(roti).changeFat(1.0).fatChange, 0.0)
        // Halving a dal without ghee must not leave less than none.
        assertTrue(none.to(.5).fatSpoons >= 0 && none.to(.5).serving().nutrients.fat >= 0)
    }

    @Test fun aRepeatUsesTheLastAmountWithTodaysFacts() {
        val last = FoodAmount(dal, count = 2.0, fatChange = 1.0).serving()
        val corrected = dal.copy(per100g = Nutrients.of(110.0, 5.0, 12.0, 3.0), measures = listOf(FoodMeasure("katori", 140.0)))
        val again = corrected.usualAmount(last)
        assertEquals(280.0, again.grams, 1e-9)
        assertEquals(1.0, again.fatChange, 1e-9)
        assertEquals(1.0, roti.usualAmount(null).count, 0.0)
        val plain = dal.copy(addedFat = null, addedFatPer100g = 0.0).usualAmount(last).serving()
        assertNull(plain.fat)
        assertEquals(1.0, dal.usualAmount(FoodServing.quick("x", Nutrients.Zero)).count, 0.0)
    }

    @Test fun measuresReadTheWayPeopleSayThem() {
        fun said(label: String, count: Double = 2.0) = FoodMeasure(label, 1.0).spoken(count)
        assertEquals("rotis", said("roti"))
        assertEquals("roti", said("roti", 1.0))
        assertEquals("katori", said("katori"))
        assertEquals("glasses (200 ml)", said("glass (200 ml)"))
        assertEquals("small phulkas", said("small phulka"))
        assertEquals("pieces (meat)", said("piece (meat)"))
        assertEquals("tbsp", said("tbsp"))
        assertEquals("medium", said("medium"))
        assertEquals("2 rotis", FoodAmount(roti, count = 2.0).serving().amountLabel())
    }

    @Test fun twoNumbersNeverStandSideBySide() {
        fun said(label: String, count: Double) = FoodMeasure(label, 200.0).amount(count)
        assertEquals(listOf("1 tray", "2 trays", "½ tray"), listOf(1.0, 2.0, .5).map { said("1 tray", it) })
        assertEquals("1 Bottle", said("One Bottle", 1.0))
        assertEquals(listOf("100 g", "2 × 100 g", "1½ × 100 g"), listOf(1.0, 2.0, 1.5).map { said("100 g", it) })
        assertEquals(listOf("10 cashews", "3 × 10 cashews"), listOf(1.0, 3.0).map { said("10 cashews", it) })
        assertEquals("a name that is only a number is kept", "2 × 1", said("1", 2.0))
        assertEquals("150 g", gramMeasure(false).let { roti.serving(it, 150.0).amountLabel() })
    }

    @Test fun anEntryIsEditedWithItsOwnNumbers() {
        val eaten = FoodAmount(dal, count = 2.0, fatChange = 1.0).serving()
        val today = dal.copy(per100g = Nutrients.of(500.0, 5.0, 12.0, 3.0), measures = dal.measures + FoodMeasure("ladle", 60.0))
        val editing = eaten.editable(today)!!
        assertEquals("unchanged when nothing is changed", eaten.nutrients, editing.serving().nutrients)
        assertEquals(listOf("katori", "ladle"), editing.food.measures.map { it.label })
        // The food is gone from the catalog or was deleted.
        assertEquals(eaten.nutrients, eaten.editable(null)!!.serving().nutrients)
        assertNull(FoodServing.quick("Party", Nutrients.of(400.0, 0.0, 0.0, 0.0)).editable(null))
    }

    @Test fun aQuickAddLeavesUnstatedMacrosUnknown() {
        val quick = FoodServing.quick("Party", Nutrients(listOf(400.0, null, null, null, null, null, null, null, null, null)))
        val totals = NutrientTotals(listOf(quick, FoodAmount(roti).serving()))
        assertEquals(1, totals.unknownIn(Nutrient.PROTEIN))
        assertEquals(3.6, totals.protein, 1e-9)
        assertEquals(quick, NutritionCodec.decode(NutritionCodec.encode(NutritionLog(meals = listOf(SavedMeal("m", "M", listOf(quick), 1))))).meals.single().items.single())
        assertTrue(NutrientTotals(listOf(roti.copy(per100g = quick.per100g).serving())).missing(Nutrient.PROTEIN))
    }

    @Test fun theKeypadTypesAmounts() {
        fun typed(keys: String) = keys.fold("") { text, key -> typeAmount(text, key) }
        assertEquals("125", typed("125"))
        assertEquals("1.25", typed("1.257"))
        assertEquals("0.5", typed(".5"))
        assertEquals("5", typed("005"))
        assertEquals("1", typed("1.5<<"))
        assertEquals("", typed("<"))
        assertEquals("12345", typed("123456"))
    }

    @Test fun aRecipeIsRightPerServingWhateverItWeighsCooked() {
        val ghee = Food("of:ghee", "Ghee", Nutrients.of(878.0, .1, 0.0, 97.6))
        val draft = RecipeDraft("Mum's dal", listOf(RecipeItem(dal.id, dal.name, dal.per100g, 400.0), RecipeItem(ghee.id, ghee.name, ghee.per100g, 20.0)), servings = 4.0)
        assertNull(draft.problem)
        val serving = draft.build("mine").serving()
        assertEquals((400 + 175.6) / 4, serving.nutrients.kcal, .01)
        assertEquals(serving.nutrients.kcal, draft.copy(cookedGrams = 700.0).build("mine").serving().nutrients.kcal, .01)
        assertEquals(CookingFat.GHEE, draft.build("mine").addedFat)
        assertEquals(5 / 4.5, FoodAmount(draft.build("mine")).recipeFat, 1e-6)
        assertEquals("Say how many servings it makes", draft.copy(servings = null).problem)
        // Starting from an existing recipe, extra ghee also adds its weight to the pot, and the katori stays.
        val base = draft.build("mine").copy(id = "of:base", measures = listOf(FoodMeasure("katori", 150.0)))
        val richer = RecipeDraft.from(base).let { it.copy(items = it.items.map { item -> if (item.foodId == ghee.id) item.copy(grams = 40.0) else item }) }
        assertEquals(440.0, richer.finishedGrams, 1e-9)
        assertEquals("katori", richer.build("mine2").defaultMeasure.label)
        assertEquals(draft.items, NutritionCodec.decodeItems(NutritionCodec.encodeItems(draft.items)))
        assertEquals(4.0, RecipeDraft.from(draft.build("mine")).servings!!, 1e-9)
    }
}
