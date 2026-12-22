package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSearchTest {
    private fun top(query: String, count: Int = 3) = FoodTestData.index.search(query).take(count).map { it.id.removePrefix("of:") }
    private fun assertFirst(food: String, vararg queries: String) =
        queries.forEach { assertEquals("first result for \"$it\" in ${top(it)}", food, top(it).firstOrNull()) }
    private fun assertNear(food: String, vararg queries: String) =
        queries.forEach { assertTrue("$food in the top 3 for \"$it\", got ${top(it)}", food in top(it)) }

    @Test fun everydayFoodsComeFirstUnderEachOfTheirNames() {
        assertFirst("roti", "roti", "chapati", "phulka", "chapatti", "chapathi", "rotli")
        assertFirst("dahi", "dahi", "curd", "yogurt", "thayir")
        assertFirst("rice_cooked", "rice", "chawal", "steamed rice", "bhaat")
        assertFirst("poha", "poha", "pohe", "kanda poha", "avalakki")
        assertFirst("chai", "chai", "tea", "chay")
        assertFirst("egg_boiled", "boiled egg", "ubla anda", "egg boiled")
        assertFirst("banana", "banana", "kela")
        assertFirst("idli", "idli", "idly")
        assertFirst("dosa-plain", "dosa", "dosai", "plain dosa")
        assertFirst("paneer", "paneer", "panir")
        assertFirst("ghee", "ghee", "ghi")
    }

    @Test fun ingredientsMatchUnderAnyLanguage() {
        assertNear("bhindi-fry", "bhindi", "okra", "lady finger", "bhendi", "vendakkai")
        assertNear("aloo-gobi", "aloo gobi", "alu gobhi", "potato cauliflower", "gobi aloo")
        assertNear("curd-rice", "curd rice", "dahi chawal", "thayir sadam")
        assertNear("rajma-chawal", "rajma chawal", "rajma rice")
        assertNear("chole", "chole", "chhole", "chana masala", "cholay")
        assertNear("palak-paneer", "palak paneer", "saag paneer", "spinach paneer")
        assertNear("mutton-curry", "mutton curry", "gosht curry", "bakre ka gosht")
        assertNear("fish-curry-mustard", "shorshe maach", "sarson machli")
    }

    @Test fun hindiScriptWorks() {
        assertFirst("roti", "रोटी", "चपाती")
        assertFirst("dahi", "दही")
        assertFirst("rice_cooked", "चावल")
        assertFirst("chai", "चाय")
        assertNear("aloo-paratha", "आलू पराठा", "आलू परांठा")
        assertNear("samosa", "समोसा")
        assertNear("bhindi-fry", "भिंडी")
    }

    @Test fun gujaratiFoodIsFoundUnderItsOwnNames() {
        assertNear("bhakhri", "bhakhri", "bhakri gujarati", "ભાખરી")
        assertFirst("thepla", "thepla", "methi thepla", "methi na thepla")
        assertNear("dhebra", "dhebra", "bajri na dhebra", "ઢેબરા")
        assertNear("fafda", "fafda", "fafada", "ફાફડા")
        assertNear("ringan-olo", "ringan no olo", "ringan olo", "રીંગણનો ઓળો")
        assertNear("undhiyu", "undhiyu", "undhiu", "ઊંધિયું")
        assertFirst("cofid-15-778", "gujarati dal", "khatti mithi dal")
        assertNear("sev-tameta", "sev tameta nu shaak", "sev tamatar")
        assertNear("khichu", "khichu", "ખીચું")
        assertNear("handvo", "handvo", "handva", "હાંડવો")
        assertNear("khandvi", "khandvi", "ખાંડવી")
        assertNear("dhokla", "khaman", "nylon khaman", "ખમણ")
        assertNear("green_chana", "jinjra", "jinjara", "zinzra", "green chana", "hara chana", "cholia", "લીલા ચણા")
    }

    @Test fun fruitIsFoundInEnglishHindiAndGujarati() {
        assertFirst("banana", "kela", "kelu", "કેળું"); assertFirst("mango", "mango", "keri", "aam")
        assertNear("sitaphal", "sitafal", "sitaphal", "custard apple"); assertNear("chikoo", "chikoo", "chiku", "sapota")
        assertNear("guava", "guava", "jamfal", "amrud", "peru"); assertNear("pomegranate", "dadam", "anar", "pomegranate")
        assertNear("papaya", "papaya", "papayu", "papita"); assertNear("watermelon", "tarbuch", "tarbooz", "watermelon")
        assertNear("orange", "santra", "orange", "narangi", "mosambi"); assertNear("grapes", "draksh", "angoor", "grapes")
        assertNear("apple", "apple", "safarjan", "seb"); assertNear("pineapple", "ananas", "pineapple")
        assertNear("jamun", "jamun", "jambu"); assertNear("litchi", "litchi", "lychee"); assertNear("dragon_fruit", "dragon fruit", "kamalam")
    }

    @Test fun slipsOfTheFingerStillFindTheFood() {
        assertNear("chicken-biryani", "chiken biryani", "chicken briyani", "chicken biriyani", "chikcen biryani")
        assertNear("paneer-butter-masala", "paner butter masala", "panner butter masala")
        assertNear("sambar", "smabar", "sambhar", "sambaar")
        assertNear("samosa", "samossa", "smosa")
        assertNear("upma", "uppma", "upma")
        assertNear("khichdi", "khichri", "kichdi", "khichadi")
        assertNear("gulab-jamun", "gulab jamoon", "gulabjamun", "gulab jaman")
    }

    @Test fun oneOrTwoLettersAlreadyNarrowTheList() {
        assertTrue(top("ro").any { it.startsWith("roti") })
        assertTrue("dal-tadka" in top("dal t"))
        assertTrue(top("sam", 5).containsAll(listOf("samosa", "sambar")))
        assertTrue(FoodTestData.index.search("  ").isEmpty())
        assertTrue(FoodTestData.index.search("zzzzqq").isEmpty())
        assertTrue(FoodTestData.index.search("ki").isEmpty())
    }

    @Test fun cookedFoodWinsUnlessRawIsAskedFor() {
        assertFirst("rice_raw", "raw rice", "rice raw")
        assertTrue(top("moong dal").first() != "moong_dal")
        assertFirst("moong_dal", "moong dal raw")
    }

    @Test fun familiarFoodsMoveUp() {
        val plain = FoodTestData.index.search("paratha").first()
        assertEquals("of:paratha-plain", plain.id)
        assertEquals("of:gobi-paratha", FoodTestData.index.search("paratha", mapOf("of:gobi-paratha" to 9)).first().id)
    }

    @Test fun packagedFoodsAreFoundByBrandAndProduct() {
        val index = FoodSearchIndex(FoodTestData.packaged, FoodTestData.words)
        assertTrue(index.search("britannia marie").first().name.contains("marie", ignoreCase = true))
        assertTrue(index.search("amul butter").take(5).any { it.brand.contains("amul", true) || it.name.contains("amul", true) })
        assertTrue(index.search("maggi").isNotEmpty())
    }

    /** Packs people buy every week, typed the way they say them, and the maker's own label comes first. */
    @Test fun makersLabelsAreFoundTheWayPeopleAsk() {
        val index = FoodSearchIndex(FoodTestData.packaged, FoodTestData.words)
        mapOf(
            "milky mist low fat paneer" to "Milky Mist", "milky mist skyr" to "Milky Mist", "greek yoghurt milky mist" to "Milky Mist",
            "milld roti" to "MillD", "whole truth protein" to "The Whole Truth", "whole truth protein bar" to "The Whole Truth",
            "muscle nectar protein" to "Muscle Nectar", "muscle nectar whey" to "Muscle Nectar",
            "mccain fries" to "McCain", "lays magic masala" to "Lay's", "balaji wafers" to "Balaji", "balaji sev" to "Balaji",
            "veeba mayo" to "Veeba", "kissan ketchup" to "Kissan", "schezwan sauce" to "Ching's Secret", "amul high protein" to "Amul",
        ).forEach { (query, brand) ->
            val first = index.search(query).firstOrNull()
            assertEquals("$query found ${first?.brand} ${first?.name}", brand to FoodKind.MAKER, first?.brand to first?.kind)
        }
        assertEquals("Air Fryer French Fries", index.search("mccain air fry fries").first().name)
    }

    @Test fun searchKeepsUpWithTyping() {
        val packaged = FoodSearchIndex(FoodTestData.packaged, FoodTestData.words)
        val queries = listOf("r", "ro", "roti", "chicken biryani", "paner buter masla", "अ", "britannia good day", "xyzzyx")
        repeat(20) { queries.forEach { FoodTestData.index.search(it); packaged.search(it) } }
        val started = System.nanoTime()
        repeat(10) { queries.forEach { FoodTestData.index.search(it); packaged.search(it) } }
        val average = (System.nanoTime() - started) / 1e6 / (10 * queries.size)
        println("Food search: %.2f ms on average over both catalogs".format(average))
        assertTrue("$average ms per search", average < 25)
    }

    @Test fun spellingHelpers() {
        listOf("pakoda" to "pakora", "aloo" to "alu", "sabzi" to "sabji", "chhole" to "chole", "phulka" to "fulka", "wada" to "vada",
            "dhal" to "dal").forEach { (a, b) -> assertEquals("$a / $b", foodSound(a), foodSound(b)) }
        assertTrue(withinEdits("samosa", "smaosa", 1))
        assertTrue(!withinEdits("dal", "dosa", 1))
        assertEquals(listOf("sabzi", "आलू"), foodWords("Sabzi, आलू!"))
        assertEquals(foodWords("पकोड़ा"), foodWords("पकोड़ा"))
    }
}
