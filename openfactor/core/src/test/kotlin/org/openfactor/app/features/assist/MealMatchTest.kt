package org.openfactor.app

import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Names and numbers a model plausibly gives, against the bundled foods. The numbers are typical values, not any real answer. */
class MealMatchTest {
    private val packs = FoodSearchIndex(FoodTestData.packaged, FoodTestData.words)
    private val matcher = MealMatcher(listOf(FoodTestData.index::search, packs::search), FoodTestData.words)
    private fun guess(name: String, amount: Double, unit: String, grams: Double, kcal: Double?, others: List<String> = emptyList(), sure: Boolean = true) =
        MealGuess(name, others, amount, unit, grams, kcal?.let { Nutrients.of(it, 1.0, 1.0, 1.0) }, sure)
    private fun item(guess: MealGuess, photo: Boolean = true) = matcher.item("1", guess, photo, "Test model")

    @Test fun `foods the app has are found under the names people use`() {
        listOf("Roti" to "roti", "Chapati" to "roti", "Dal tadka" to "dal-tadka", "Toor dal" to "dal-tadka", "Steamed rice" to "rice_cooked", "Rice" to "rice_cooked",
            "Plain yogurt" to "dahi", "Masala chai" to "chai", "Boiled egg" to "egg_boiled", "Veg biryani" to "veg-biryani", "Chole" to "chole").forEach { (name, id) ->
            val food = FoodTestData.food(id)
            val item = item(guess(name, 1.0, "g", 100.0, food.per100g.kcal * 1.08))
            assertEquals(name, "of:$id", item.serving?.foodId)
            assertFalse(name, item.doubtful)
            assertEquals("the app's own numbers are used", food.per100g, item.serving?.per100g)
        }
    }

    @Test fun `energy tells cooked rice from raw`() {
        assertEquals("of:rice_cooked", item(guess("White rice", 150.0, "g", 150.0, 130.0)).serving?.foodId)
        assertEquals("of:rice_raw", item(guess("Raw rice", 100.0, "g", 100.0, 360.0)).serving?.foodId)
    }

    @Test fun `a food the app does not have keeps the model's numbers and says whose they are`() {
        val item = item(guess("Bibimbap", 1.0, "bowl", 400.0, 130.0))
        val serving = item.serving!!
        assertEquals(FoodKind.AI, serving.kind)
        assertTrue(serving.kind.estimate)
        assertNull(serving.foodId)
        assertEquals("Test model", serving.cite)
        assertEquals("1 bowl", serving.amountLabel())
        assertEquals(520.0, serving.nutrients.kcal, .01)
        assertNull("what was not said stays unknown", serving.nutrients[Nutrient.FIBRE])
    }

    @Test fun `a namesake with very different energy is not taken`() {
        val taken = item(guess("Avocado toast", 1.0, "slice", 120.0, 190.0)).serving!!
        assertEquals(taken.name, FoodKind.AI, taken.kind)
    }

    @Test fun `nothing is invented when there are no numbers at all`() {
        val item = item(guess("Bibimbap", 1.0, "bowl", 400.0, null))
        assertNull(item.serving)
        assertTrue(item.doubtful)
    }

    @Test fun `doubt is passed on, with other foods to choose`() {
        val item = item(guess("Dal tadka", 1.0, "katori", 150.0, 90.0, listOf("Sambar"), sure = false))
        assertTrue(item.doubtful)
        assertTrue("of:sambar" in item.options)
        val chosen = item.choose(FoodTestData.food("sambar"), photo = true)
        assertEquals("of:sambar", chosen.serving?.foodId)
        assertEquals("1 katori", chosen.serving?.amountLabel())
        assertFalse(chosen.doubtful)
        assertTrue("the first answer can be taken back", "of:dal-tadka" in chosen.options)
    }

    @Test fun `words keep the count that was said and a photo keeps the size that was seen`() {
        val roti = FoodTestData.food("roti")
        assertEquals("2 rotis", roti.portion(guess("Roti", 2.0, "piece", 140.0, 260.0), photo = false).amountLabel())
        assertEquals("140 g", roti.portion(guess("Roti", 1.0, "piece", 140.0, 260.0), photo = true).amountLabel())
        assertEquals("2 large rotis", roti.portion(guess("Roti", 2.0, "piece", 110.0, 260.0), photo = true).amountLabel())
        val dal = FoodTestData.food("dal-tadka")
        assertEquals("1½ katori", dal.portion(guess("Dal", 1.0, "katori", 225.0, 90.0), photo = true).amountLabel())
        assertEquals("1 katori", dal.portion(guess("Dal", 1.0, "katori", 225.0, 90.0), photo = false).amountLabel())
        assertEquals("180 g", dal.portion(guess("Dal", 180.0, "g", 180.0, 90.0), photo = true).amountLabel())
    }

    @Test fun anOutOfRangePortionCannotBeOffered() {
        val salt = Food("salt", "Salt", Nutrients.of(0.0, 0.0, 0.0, 0.0, null, null, null, 39000.0))
        assertEquals(null, salt.portionOrNull(guess("Salt", 3000.0, "g", 3000.0, 0.0), photo = false))
    }

    @Test fun `only a sentence is offered as a meal`() {
        listOf("2 rotis, dal and a katori of rice", "roti and dal", "ek katori dal", "poha + chai", "रोटी और दाल", "had some leftover rice with curd").forEach { assertTrue(it, readsAsMeal(it)) }
        listOf("roti", "dal tadka", "paneer butter masala", "chicken 65", "8901058000290", "", "7 up").forEach { assertFalse(it, readsAsMeal(it)) }
    }

    @Test fun `an estimate survives storage and older versions can still open it`() {
        val serving = item(guess("Bibimbap", 1.0, "bowl", 400.0, 130.0)).serving!!
        val log = NutritionLog(entries = listOf(FoodEntry("e", LocalDate.of(2026, 12, 22), Meal.LUNCH, serving, 1)))
        val stored = NutritionCodec.encode(log)
        assertEquals(serving, NutritionCodec.decode(JSONObject(stored.toString())).entries.single().serving)
        val written = stored.toString()
        assertTrue("versions before this one refuse kinds they do not know", "\"kind\":\"RECIPE\"" in written && "\"AI\"" !in written)
    }

    @Test fun `the bundled foods hold no model's numbers`() {
        assertTrue((FoodTestData.catalog + FoodTestData.packaged).none { it.kind == FoodKind.AI })
    }
}
