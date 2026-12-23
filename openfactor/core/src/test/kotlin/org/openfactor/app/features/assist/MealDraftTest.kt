package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MealDraftTest {
    private val per100 = Nutrients(listOf(190.0, 5.0, 18.0, 11.0) + List(Nutrient.entries.size - 4) { null })
    private val toast = MealGuess("Avocado toast", listOf("Peanut butter toast"), 2.0, "piece", 280.0, per100, false)
    private val estimate = FoodServing(null, "Avocado toast", FoodKind.AI, "Gemini", per100, 280.0, FoodMeasure("piece", 140.0))
    private val draft = MealDraft("a", 20_000, Meal.LUNCH, "avocado toast and something", true, MealPhase.DONE, null,
        listOf(MealItem("1", toast, estimate, listOf("of:bread"), true), MealItem("2", toast.copy(name = "Something", per100g = null), null, emptyList(), true)), true, "Gemini", 5)

    private fun MealDraft.reread() = MealDraft.fromJson(JSONObject(json().toString()))

    @Test fun everythingAboutAMealThatIsNotLoggedSurvives() {
        assertEquals(draft, draft.reread())
        assertEquals("unknown stays unknown", null, draft.reread().items[0].serving!!.nutrients[Nutrient.FIBRE])
        AiProblem.entries.forEach { problem -> draft.copy(phase = MealPhase.FAILED, problem = problem).let { assertEquals(it, it.reread()) } }
    }

    @Test fun aRequestThatWasUnderWayIsOverWhenTheAppComesBack() {
        val reading = draft.copy(phase = MealPhase.READING).reread().reopened()
        assertEquals(MealPhase.FAILED to AiProblem.STOPPED, reading.phase to reading.problem)
        assertEquals("half an answer is not shown as a whole one", 0, reading.items.size)
        assertEquals("what was said is kept", draft.words, reading.words)
        assertEquals(draft, draft.reopened())
    }

    @Test fun readingAgainNeverLosesWhatTheFirstReadingFound() {
        val again = draft.copy(phase = MealPhase.READING, items = emptyList(), before = draft.items, beforeBy = draft.by, by = "Other")
        assertEquals(again, again.reread())
        val stopped = again.reread().reopened()
        assertEquals(MealPhase.DONE to draft.items, stopped.phase to stopped.items)
        assertEquals(draft.by, stopped.by)
        val legacy = draft.json().put("always", org.json.JSONArray(listOf("removed note")))
        assertEquals(false, MealDraft.fromJson(legacy).json().has("always"))
        assertEquals(AiProblem.OFFLINE, again.failed(AiProblem.OFFLINE).problem)
        assertEquals("a meal kept by the version before this one still opens", draft, MealDraft.fromJson(JSONObject(draft.json().toString()).apply { remove("always"); remove("before") }))
    }

    @Test fun whatWasSaidAndWhatWasChosenSurviveClosingTheApp() {
        val told = draft.items[0].copy(guess = toast.copy(said = "rye toast", each = 40.0, total = 80.0), settled = true)
        val kept = draft.copy(items = listOf(told))
        assertEquals(kept, kept.reread())
        val old = kept.json().apply { getJSONArray("items").getJSONObject(0).let { item -> item.remove("settled"); listOf("said", "each", "total").forEach(item.getJSONObject("guess")::remove) } }
        assertEquals("a meal from the version before", kept.copy(items = listOf(draft.items[0])), MealDraft.fromJson(JSONObject(old.toString())))
    }

    @Test fun aFoodPutRightStaysWhenTheNextReadingCallsItSomethingElse() {
        val roti = estimate.copy(foodId = "of:roti", name = "Roti", kind = FoodKind.RECIPE)
        val right = MealItem("1", toast.copy(name = "Roti"), roti.copy(foodId = "of:phulka"), listOf("of:roti"), settled = true)
        val again = MealItem("9", toast.copy(name = "Chapati"), roti)
        fun read(vararg before: MealItem) = draft.copy(phase = MealPhase.READING, items = listOf(again), before = before.toList()).answered(false).items.single()
        assertEquals(right, read(right))
        assertEquals("another roti was there all along", again, read(right, MealItem("2", toast.copy(name = "Chapati"), roti)))
    }

    @Test fun readingAgainKeepsAFoodThatWasPutRightUnlessTheNoteChangedIt() {
        val right = draft.items[0].copy(serving = estimate.copy(name = "Chosen toast"), doubtful = false, settled = true)
        fun again(new: MealItem) = draft.copy(phase = MealPhase.READING, items = listOf(new), before = listOf(right)).answered(false).items.single()
        assertEquals(right, again(draft.items[0]))
        val changed = draft.items[0].copy(guess = toast.copy(said = "rye toast"))
        assertEquals("they wrote something new about it", changed, again(changed))
        assertEquals("what nobody touched is read anew", draft.items[0], draft.copy(items = listOf(draft.items[0]), before = listOf(right.copy(settled = false))).answered(false).items.single())
    }

    @Test fun onlyFoodsWithNumbersCount() {
        assertEquals(1, draft.ready.size)
        assertEquals(532.0, draft.kcal, 1e-9)
        assertEquals(0.0, draft.without("1").kcal, 1e-9)
        val rice = Food("of:rice", "Rice", per100)
        assertEquals(listOf("1", "2", "3"), draft.with(rice.pickedItem("3", FoodAmount(rice))).items.map { it.id })
        assertEquals(listOf("1", "2"), draft.with(draft.items[0].copy(doubtful = false)).items.map { it.id })
    }

    @Test fun anEstimateInTheLogStillOpensInVersionsThatNeverHeardOfIt() {
        val entry = FoodEntry("e", java.time.LocalDate.of(2026, 12, 22), Meal.LUNCH, estimate, 1)
        val stored = NutritionCodec.encodeEntries(listOf(entry))
        assertEquals("RECIPE", stored.getJSONObject(0).getString("kind"))
        assertEquals(listOf(entry), NutritionCodec.decodeEntries(JSONArray(stored.toString())))
        assertNull(NutritionCodec.decodeEntries(stored).single().serving.foodId)
    }
}
