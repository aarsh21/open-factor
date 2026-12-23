package org.openfactor.app

import org.junit.After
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
        for ((note, answer) in listOf("zorbo chilla" to guess("Chilla", kcal = 180.0, said = "zorbo chilla"), "not normal chilla, zorbo chilla" to guess("Chilla", kcal = 180.0), "jackfruit biryani, not chicken" to guess("Chicken biryani", 1.0, "plate", 300.0, 160.0))) {
            val item = read(note, answer)
            assertNull(note, item.serving)
            assertTrue(note, item.doubtful && item.options.isNotEmpty())
            assertTrue(note, item.name.lowercase() in note)
            assertTrue("what it was not is not offered", item.options.none { it == "of:chicken-biryani" })
        }
    }

    @Test fun `only what goes by one of their words is offered for a word nobody knows`() {
        val offered = read("zorbo chilla", guess("Chilla", kcal = 180.0, said = "zorbo chilla")).options.map { FoodTestData.food(it.removePrefix("of:")).let { food -> "${food.name} ${food.aliases} ${food.hindi}" } }
        assertTrue("$offered", offered.isNotEmpty() && offered.all { food -> foodWords(food).any { it in setOf("chilla", "cheela", "chila", "pudla") } })
    }

    @Test fun `their words can be kept with an estimate, and it says so`() {
        val item = read("zorbo chilla of 90 g", guess("Chilla", kcal = 180.0, said = "zorbo chilla")).estimated("Test model")!!
        assertEquals("Zorbo chilla" to FoodKind.AI, item.serving!!.let { it.name to it.kind })
        assertEquals(90.0, item.serving!!.grams, .01)
        assertNull("there is nothing to estimate from", read("zorbo chilla", guess("Chilla", said = "zorbo chilla")).estimated("Test model"))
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

    private fun roti(amount: Double = 2.0) = guess("Roti", amount, "piece", 40.0 * amount, 260.0)
    private val dal = guess("Dal tadka", 2.0, "katori", 300.0, 95.0)
    private fun same(note: String, answer: MealGuess, always: List<String> = emptyList(), flagged: Boolean = false) {
        val before = matcher.item("1", answer, true, "Test model")
        val item = read(note, answer, always)
        if (before.serving != item.serving || (before.doubtful || flagged) != item.doubtful)
            changed += "\n$note $always: ${before.serving?.name} ${before.serving?.grams} g ${before.doubtful || flagged} became ${item.name} ${item.serving?.grams} g ${item.doubtful}"
    }
    /** Every note that changed an answer it should have left alone. */
    private val changed = ArrayList<String>()
    @After fun `nothing changed that should not have`() = assertEquals("", changed.joinToString(""))

    @Test fun `what went into a dish is not what the dish weighs`() {
        same("roti with 5 g ghee", roti())
        same("chai with 5 g sugar", guess("Masala chai", 1.0, "cup", 150.0))
        same("", guess("Masala chai", 1.0, "cup", 150.0), listOf("my chai has 5 g sugar"))
        same("5 g sugar wali chai", guess("Masala chai", 1.0, "cup", 150.0))
        same("chicken curry with 30 g protein", guess("Chicken curry", 1.0, "katori", 150.0))
        same("chicken curry with 100 g chicken", guess("Chicken curry", 1.0, "katori", 150.0))
        same("bread with 10 g butter", guess("White bread", 2.0, "slice", 50.0))
        same("oats with 200 ml milk", guess("Oats", 40.0, "g", 40.0))
        same("100 g paneer", guess("Paneer butter masala", 1.0, "katori", 150.0), flagged = true)
    }

    @Test fun `each weight goes to the food beside it`() {
        val rice = guess("Steamed rice", 1.0, "katori", 150.0, 130.0)
        for (note in listOf("20 g each roti 180 g rice", "roti 20 g each, rice 180 g", "2 rotis 20 g each with 180 g rice", "180 g rice and each roti is 20 g")) {
            assertEquals(note, 40.0, read(note, roti()).serving!!.grams, .01)
            assertEquals(note, 180.0, read(note, rice).serving!!.grams, .01)
        }
        assertEquals("200g chicken curry", 200.0, read("200g chicken curry", guess("Chicken curry", 1.0, "katori", 150.0)).serving!!.grams, .01)
        assertEquals("the weight first, all the way", 200.0, read("150g rice 200g dal 50g curd", guess("Dal tadka", 1.0, "katori", 150.0, 95.0)).serving!!.grams, .01)
        assertEquals("the food first, all the way", 180.0, read("dal 100 g rice 180 g", rice).serving!!.grams, .01)
        assertEquals(100.0, read("dal 100 g rice 180 g", guess("Dal tadka", 1.0, "katori", 150.0, 95.0)).serving!!.grams, .01)
        assertTrue("it could be either's", read("dal 100 g rice", rice).doubtful)
        assertEquals(1_200.0, read("1,200 ml milk", guess("Milk", 1_000.0, "ml", 1_000.0)).serving!!.grams, .01)
    }

    @Test fun `a weight that does not say each or all is not taken for all`() {
        for (note in listOf("my rotis are 20 g", "rotis at home weigh 20 g", "20 gm ki roti")) {
            val item = read(note, roti())
            assertEquals(note, 40.0, item.serving!!.grams, .01)
            assertTrue(note, item.doubtful)
        }
        assertEquals(75.0, read("", roti(3.0), listOf("rotis at home weigh 25 g")).serving!!.grams, .01)
        assertEquals(400.0, read("dal katori is 200 ml", dal).serving!!.grams, .01)
        assertEquals("all of it", 300.0, read("300 g dal in 2 katori", dal).serving!!.grams, .01)
        assertEquals("thirty almonds do not weigh 30 g each", 30.0, read("almonds were 30 g", guess("Almonds", 25.0, "piece", 30.0)).serving!!.grams, .01)
    }

    @Test fun `what was cooked or left is not what was eaten`() {
        val rice = guess("Steamed rice", 125.0, "g", 125.0, 130.0)
        for (note in listOf("250 g rice cooked, i ate half", "i left 50 g rice", "50 g uncooked rice", "50 g raw rice")) same(note, rice, flagged = true)
    }

    @Test fun `the food named after nahi is the one that was eaten`() {
        for (note in listOf("gehu ki nahi bajre ki roti", "गेहूं की नहीं बाजरे की रोटी", "gehu ki nahi, bajre ki roti")) {
            assertEquals(note, "of:bajra-roti", read(note, guess("Bajra roti", 2.0, "piece", 80.0)).serving?.foodId)
            assertEquals(note, "of:bajra-roti", read(note, roti()).serving?.foodId)
        }
        assertEquals("of:gobi-paratha", read("aloo ka nahi gobi ka paratha", guess("Gobi paratha", 1.0, "piece", 100.0)).serving?.foodId)
        assertFalse("paneer" in read("paneer ki nahi tofu ki sabzi", guess("Paneer sabzi", 1.0, "katori", 150.0)).serving?.name.orEmpty().lowercase())
        same("dal nahi khayi roti khayi", roti())
        same("bajra no rotla", guess("Bajra rotla", 1.0, "piece", 100.0))
    }

    @Test fun `foods written without commas stay the foods they are`() {
        val rice = guess("Steamed rice", 1.0, "katori", 150.0, 130.0)
        for (note in listOf("dal chawal", "rajma chawal", "kadhi chawal", "sambar rice", "curd rice", "chicken rice")) same(note, rice)
        for (note in listOf("idli sambar chutney", "dosa sambar chutney", "idli dosa sambar chutney")) {
            same(note, guess("Sambar", 1.0, "katori", 150.0)); same(note, guess("Coconut chutney", 2.0, "tbsp", 30.0))
            same(note, guess("Idli", 2.0, "piece", 80.0)); same(note, guess("Plain dosa", 1.0, "piece", 90.0))
        }
        assertEquals("of:paneer-paratha", read("paneer paratha", guess("Paratha", 1.0, "piece", 80.0)).serving?.foodId)
        assertEquals("of:jeera-rice", read("jeera rice", rice).serving?.foodId)
    }

    @Test fun `everyday words are not a kind of food`() {
        for (note in listOf("the dal is very spicy", "dal is yummy", "did not finish the dal", "not spicy dal", "dal was my favourite", "dinner dal", "garam dal", "mummy ke haath ki dal", "swiggy dal", "both dal", "oil free dal", "less oil dal")) same(note, dal)
        for (note in listOf("roti was burnt", "breakfast roti", "kal ki roti", "2 packets roti", "roti no extra ghee")) same(note, roti())
        same("1 scoop whey", guess("Whey protein", 1.0, "piece", 30.0)); same("2 handfuls peanuts", guess("Peanuts", 60.0, "g", 60.0))
        same("the roti was flumptious", roti(), flagged = true)
    }

    @Test fun `a stated kind counts even among everyday foods`() {
        assertEquals("Low fat paneer", read("low fat paneer", guess("Paneer", 100.0, "g", 100.0)).serving?.name)
        assertEquals("of:dahi_low", read("low fat curd", guess("Curd", 1.0, "katori", 150.0)).serving?.foodId)
        assertEquals("of:egg_white", read("only egg whites", guess("Boiled egg", 2.0, "piece", 66.0)).serving?.foodId)
        assertTrue(read("soya milk 200 ml", guess("Milk", 1.0, "glass", 250.0)).doubtful)
        assertTrue(read("almond milk coffee", guess("Coffee", 1.0, "cup", 150.0)).doubtful)
        val moong = read("moong dal not toor dal", dal)
        assertTrue("${moong.serving?.name}", moong.doubtful && "moong" in moong.serving?.name.orEmpty().lowercase())
    }

    @Test fun `what was left out or ruled out does not bring in a stranger`() {
        for (note in listOf("no sugar chai", "sugar free tea", "tea with no sugar", "chai bina cheeni")) assertEquals(note, "of:chai-no-sugar", read(note, guess("Masala chai", 1.0, "cup", 150.0)).serving?.foodId)
        val curry = guess("Chicken curry", 1.0, "katori", 150.0)
        same("chicken not mutton", curry); same("wheat roti", roti()); same("veg sandwich with cheese", guess("Veg sandwich", 1.0, "piece", 150.0))
        assertEquals("of:mutton-curry", read("mutton curry not chicken", curry).serving?.foodId)
        assertEquals("moong" , read("moong dal", dal).name.lowercase().substringBefore(' '))
    }

    @Test fun `a weight far from what was seen is never used without saying so`() {
        val oats = guess("Oats porridge", 1.0, "bowl", 250.0); val biryani = guess("Chicken biryani", 1.0, "plate", 300.0)
        for ((note, answer) in listOf("3 g ghee per roti" to guess("Roti with ghee", 2.0, "piece", 90.0), "each roti has 3 g ghee" to guess("Roti with ghee", 2.0, "piece", 90.0), "40 g oats with milk" to oats, "40 g dry oats" to oats,
            "70 g dry rice" to guess("Steamed rice", 1.0, "bowl", 200.0), "rice 70 g before cooking" to guess("Steamed rice", 1.0, "bowl", 200.0), "maggi 70 g packet" to guess("Maggi noodles", 1.0, "bowl", 300.0), "50 g soya chunks" to guess("Soya chunks curry", 1.0, "katori", 150.0),
            "rajma chawal, 150 g rice" to guess("Rajma chawal", 1.0, "plate", 350.0), "1 kg chicken biryani for 4 people" to biryani, "we made 1 kg dal" to dal, "rice 100 g no 150 g" to guess("Steamed rice", 1.0, "katori", 150.0))) same(note, answer, flagged = true)
        for ((note, answer) in listOf("chicken curry with 30 g of protein" to guess("Chicken curry", 1.0, "katori", 150.0), "dal, protein 9 g" to dal, "rice 130 calories per 100 g" to guess("Steamed rice", 1.0, "katori", 150.0), "roti made with 30 g atta" to roti())) same(note, answer)
        assertEquals(100.0, read("paneer 100 g protein 18 g", guess("Paneer", 100.0, "g", 100.0)).serving!!.grams, .01)
        assertEquals("the note before the answer", 40.0, read("2 rotis, total 40 g", rotis(each = 40.0)).serving!!.grams, .01)
    }

    @Test fun `numbers are read as people write them`() {
        for ((note, grams) in listOf("1/2 kg chicken biryani" to 500.0, "½ kg chicken biryani" to 500.0)) assertEquals(note, grams, read(note, guess("Chicken biryani", 1.0, "plate", 450.0)).serving!!.grams, .01)
        for ((note, grams) in listOf("one hundred fifty g rice" to 150.0, "ek sau pachas gram chawal" to 150.0, "two hundred grams rice" to 200.0, "rice 150/170 g" to 160.0))
            assertEquals(note, grams, read(note, guess("Steamed rice", 1.0, "katori", 170.0)).serving!!.grams, .01)
    }

    @Test fun `a kind is found among foods without commas`() {
        for (note in listOf("jowar roti dal", "dal jowar roti", "jowar roti curd")) {
            assertEquals(note, "of:jowar-roti", read(note, roti()).serving?.foodId)
            if ("dal" in note) same(note, dal)
        }
        assertEquals("of:aloo-paratha", read("aloo paratha curd", guess("Paratha", 1.0, "piece", 100.0)).serving?.foodId)
        assertTrue("ghee" in read("ghee roti", roti()).serving!!.name)
        for (note in listOf("chole kulcha", "chole kulcha lassi")) { same(note, guess("Chole", 1.0, "katori", 150.0)); same(note, guess("Kulcha", 1.0, "piece", 80.0)) }
        same("brown rice dal", dal); same("chai toast", guess("Masala chai", 1.0, "cup", 150.0)); same("milk poha", guess("Poha", 1.0, "plate", 200.0))
        for (note in listOf("didn't finish the dal", "party dal", "didn't like the dal")) same(note, dal)
        for (note in listOf("railway roti", "roti is strong")) assertTrue(note, read(note, roti()).let { it.serving?.foodId == "of:roti" && it.doubtful })
    }

    @Test fun `a pack is found by its own name`() {
        var missed = 0
        val named = FoodTestData.packaged.filter { food -> food.brand.isNotEmpty() && foodWords(food.name).containsAll(foodWords(food.brand)) && food.per100g.kcal > 0 }.filterIndexed { at, _ -> at % 9 == 0 }
        for (food in named) if (matcher.item("1", guess(food.name, 100.0, "g", 100.0).copy(per100g = food.per100g), true, "Test model").let { it.doubtful || it.serving?.foodId == null }) missed++
        assertTrue("$missed of ${named.size}", named.size > 100 && missed < named.size / 50)
    }

    @Test fun `two kinds of one food are not mixed up`() {
        same("1 jowar roti and 2 wheat rotis", roti(), flagged = true)
        same("2 jowar rotis 30 g each, 1 wheat roti 40 g", roti(1.0), flagged = true)
        assertEquals("of:jowar-roti", read("1 jowar roti and 2 wheat rotis", guess("Jowar roti", 1.0, "piece", 40.0)).serving?.foodId)
    }

    @Test fun `an answer that followed the note is left alone`() =
        same("not paneer, it is tofu", guess("Tofu butter masala", 1.0, "katori", 150.0, 170.0))

    @Test fun `weights are read in Hindi and Gujarati script`() {
        for (note in listOf("हर रोटी 20 ग्राम की है", "દરેક રોટલી 20 ગ્રામ ની છે", "हर रोटी २० ग्राम"))
            assertEquals(note, 40.0, read(note, roti()).serving!!.grams, .01)
    }
}
