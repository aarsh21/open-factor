package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What someone writes about their own food holds, whatever the answer and the food list would rather say. All made up. */
class MealRemarksTest {
    private val packs = FoodSearchIndex(FoodTestData.packaged, FoodTestData.words)
    private val matcher = MealMatcher(listOf(FoodTestData.index::search, packs::search), FoodTestData.words)
    private fun guess(name: String, amount: Double = 1.0, unit: String = "piece", grams: Double = 80.0, kcal: Double? = null, said: String = "", each: Double? = null, sure: Boolean = true, others: List<String> = emptyList()) =
        MealGuess(name, others, amount, unit, grams, kcal?.let { Nutrients.of(it, 5.0, 20.0, 3.0) }, sure, said, each)
    private fun read(note: String, guess: MealGuess, always: List<String> = emptyList(), photo: Boolean = true) = matcher.item("1", guess, photo, "Test model", matcher.remarks(note, always))
    private fun rotis(name: String = "Roti", said: String = "", each: Double? = null) = guess(name, 2.0, "piece", 80.0, 260.0, said, each)
    private val plain = FoodTestData.food("roti").per100g

    @Test fun `a named flour and a stated weight hold however the answer is worded`() {
        val note = "i am not eating normal roti i am eating milld atta wali roti, each roti averages about 20 g"
        for (answer in listOf(rotis(), rotis("Milld atta roti"), rotis("Millet roti"), rotis("Milld atta wali roti", "milld atta wali roti", 20.0))) {
            val item = read(note, answer)
            val serving = item.serving!!
            assertEquals(answer.name, "Milld atta wali roti", serving.name)
            assertEquals(answer.name, 40.0, serving.grams, .01)
            assertEquals("2 rotis (20 g)", serving.amountLabel())
            assertNotEquals("the everyday roti does not stand in", plain, serving.per100g)
            assertTrue("someone should look", item.doubtful)
            assertNull("it is not a food of the app", serving.foodId)
            assertTrue(serving.cite, "MillD" in serving.cite)
        }
        assertEquals("a remembered note counts the same", 40.0, read("", rotis(), listOf(note)).serving!!.grams, .01)
    }

    @Test fun `a variant the app knows is used, and only the one that was named`() {
        for (note in listOf("not normal roti, jowar atta wali roti", "the roti is not wheat, it is jowar", "meri roti jowar ki hai", "normal roti nahi, jowar roti", "jowar roti instead of wheat roti")) {
            val item = read(note, rotis())
            assertEquals(note, "of:jowar-roti", item.serving?.foodId)
            assertTrue(note, item.doubtful)
        }
        assertEquals("of:roti", read("2 rotis with ghee on the side", rotis()).serving?.foodId)
        assertFalse(read("2 rotis", rotis()).doubtful)
    }

    @Test fun `a word nobody here knows asks instead of guessing`() {
        for ((note, answer) in listOf("zorbo chilla" to guess("Chilla", kcal = 180.0), "jackfruit biryani, not chicken" to guess("Chicken biryani", 1.0, "plate", 300.0, 160.0))) {
            val item = read(note, answer)
            assertNull(note, item.serving)
            assertTrue(note, item.doubtful && item.options.isNotEmpty())
            assertTrue(note, item.name.lowercase() in note)
            assertTrue("what it was not is not offered", item.options.none { it == "of:chicken-biryani" })
        }
    }

    @Test fun `only what goes by one of their words is offered for a word nobody knows`() {
        val offered = read("zorbo chilla", guess("Chilla", kcal = 180.0)).options.map { FoodTestData.food(it.removePrefix("of:")).let { food -> "${food.name} ${food.aliases} ${food.hindi}" } }
        assertTrue("$offered", offered.isNotEmpty() && offered.all { food -> foodWords(food).any { it in setOf("chilla", "cheela", "chila", "pudla") } })
    }

    @Test fun `their words can be kept with an estimate, and it says so`() {
        val item = read("zorbo chilla of 90 g", guess("Chilla", kcal = 180.0)).estimated("Test model")!!
        assertEquals("Zorbo chilla" to FoodKind.AI, item.serving!!.let { it.name to it.kind })
        assertEquals(90.0, item.serving!!.grams, .01)
        assertNull("there is nothing to estimate from", read("zorbo chilla", guess("Chilla")).estimated("Test model"))
    }

    @Test fun `what it is not is never what is logged`() {
        val item = read("not normal roti", rotis())
        assertNull(item.serving)
        assertTrue(item.options.isNotEmpty() && "of:roti" !in item.options)
        val tofu = read("the paneer is tofu", guess("Paneer bhurji", 1.0, "katori", 150.0, 200.0))
        assertFalse(tofu.serving?.name.orEmpty().contains("paneer", true) && "tofu" !in tofu.serving!!.name.lowercase())
        assertTrue(tofu.doubtful)
    }

    @Test fun `stated weights are used as they are for any food`() {
        val idlis = read("3 idlis, 35 g each", guess("Idli", 3.0, "piece", 120.0, 130.0)).serving!!
        assertEquals("of:idli", idlis.foodId)
        assertEquals(105.0, idlis.grams, .01)
        assertEquals("all of it", 130.0, read("130 g dal", guess("Dal tadka", 1.0, "katori", 150.0, 95.0)).serving!!.grams, .01)
        assertEquals("the middle of what they said", 45.0, read("each roti is 20-25 g", rotis()).serving!!.grams, .01)
        val either = read("2 rotis of 20 g", rotis())
        assertTrue("each or together is not ours to say", either.doubtful)
        assertEquals("a weight nobody wrote is not believed", "of:roti", read("2 rotis", rotis(each = 33.0)).also { assertTrue(it.doubtful) }.serving?.foodId)
        assertNotEquals(66.0, read("2 rotis", rotis(each = 33.0)).serving!!.grams, .01)
    }

    @Test fun `one food's note is not put on another`() {
        val note = "jowar roti, 20 g each, and dal"
        val dal = read(note, guess("Dal tadka", 1.0, "katori", 150.0, 95.0))
        assertEquals("of:dal-tadka", dal.serving?.foodId)
        assertEquals(150.0, dal.serving!!.grams, .01)
        assertEquals("of:poha", read("no onion", guess("Poha", 1.0, "plate", 200.0, 130.0)).serving?.foodId)
    }

    @Test fun `this meal comes before what is true of every meal`() {
        val always = listOf("My rotis are millet")
        assertNotEquals("of:roti", read("", rotis(), always).serving?.foodId)
        assertEquals("of:roti", read("not millet today", rotis(), always).serving?.foodId)
        assertEquals("of:jowar-roti", read("jowar roti", rotis(), always).serving?.foodId)
    }

    @Test fun `without a note nothing is different`() {
        for (answer in listOf(rotis(), guess("Dal tadka", 1.0, "katori", 150.0, 95.0), guess("Bibimbap", 1.0, "bowl", 400.0, 130.0)))
            assertEquals(matcher.item("1", answer, true, "Test model"), read("", answer))
    }
}
