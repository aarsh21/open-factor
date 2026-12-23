package org.openfactor.app

import java.time.LocalTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionLogTest {
    private val today = FoodTestData.today
    private val roti = FoodTestData.food("roti")
    private val dal = FoodTestData.food("dal-tadka")
    private val chai = FoodTestData.food("chai")

    @Test fun loggingEditingDeletingAndUndo() {
        val saved = mutableListOf<AppData>()
        var now = 1_000L
        val commands = FoodTestData.commands(saved = saved, now = { now })
        assertFalse(commands.data.value.preferences.foodTracking)
        val entry = commands.logFood(roti.serving(count = 2.0), today, Meal.LUNCH)
        assertTrue("logging turns food on", commands.data.value.preferences.foodTracking)
        assertEquals("durable before it is shown", saved.last(), commands.data.value)
        now = 5_000
        commands.updateFoodEntry(entry.copy(serving = roti.serving(count = 3.0), meal = Meal.DINNER))
        val edited = commands.data.value.nutrition.entries.single()
        assertEquals(3.0, edited.serving.count, 1e-9)
        assertEquals(1_000L to 5_000L, edited.loggedAt to edited.updatedAt)
        val before = commands.data.value.nutrition
        val removed = commands.deleteFoodEntries(setOf(entry.id))
        assertTrue(commands.data.value.nutrition.entries.isEmpty())
        commands.updateFoodEntry(edited)
        assertTrue("an edit does not bring back a deleted entry", commands.data.value.nutrition.entries.isEmpty())
        commands.restoreFoodEntries(removed)
        commands.restoreFoodEntries(removed)
        assertEquals(before, commands.data.value.nutrition)
    }

    @Test fun aLoggedDayNeverChangesWhenTheFoodDoes() {
        val commands = FoodTestData.commands()
        val mine = commands.saveOwnFood(Food("mine", " Aai's dal ", Nutrients.of(90.0, 5.0, 12.0, 2.5), listOf(FoodMeasure("katori", 150.0))))
        assertEquals("Aai's dal", mine.name)
        commands.logFood(mine.serving(), today, Meal.LUNCH)
        val before = commands.data.value.nutrition.day(today).totals.kcal
        commands.saveOwnFood(mine.copy(per100g = Nutrients.of(200.0, 5.0, 12.0, 14.0)))
        val removed = commands.deleteOwnFood("mine")!!
        assertEquals(before, commands.data.value.nutrition.day(today).totals.kcal, 0.0)
        commands.restoreOwnFood(removed)
        assertEquals(200.0, commands.data.value.nutrition.foods.single().per100g.kcal, 0.0)
    }

    @Test fun correctingAFoodCorrectsTheDayItWasEditedFromAndUndoPutsEverythingBack() {
        val commands = FoodTestData.commands()
        val mine = commands.saveOwnFood(Food("mine", "Thali", Nutrients.of(100.0, 5.0, 12.0, 2.5), listOf(FoodMeasure("1 tray", 300.0))))
        commands.logFood(mine.serving(), today.minusDays(4), Meal.LUNCH)
        commands.logFood(mine.serving(count = 2.0), today, Meal.LUNCH)
        commands.logFood(mine.serving(gramMeasure(false), 150.0), today, Meal.DINNER)
        commands.logFood(roti.serving(), today, Meal.DINNER)
        val before = commands.data.value.nutrition
        val edit = commands.saveFoodEdit(mine.copy(name = "Lunch thali", per100g = Nutrients.of(200.0, 5.0, 12.0, 2.5), measures = listOf(FoodMeasure("tray", 250.0))), setOf(today))
        val log = commands.data.value.nutrition
        assertEquals("earlier days keep what was eaten", before.day(today.minusDays(4)).totals.kcal, log.day(today.minusDays(4)).totals.kcal, 0.0)
        val (lunch, weighed, bread) = log.day(today).entries.map { it.serving }
        assertEquals(listOf("Lunch thali", "2 trays", "1000"), listOf(lunch.name, lunch.amountLabel(), lunch.nutrients.kcal.foodNumber(0)))
        assertEquals("weighed food keeps its weight", 150.0 to 300.0, weighed.grams to weighed.nutrients.kcal)
        assertEquals(roti.serving(), bread)
        assertEquals(2, edit.entries.size)
        commands.undoFoodEdit(edit)
        val after = commands.data.value.nutrition
        assertEquals(before.entries.map { it.serving }, after.entries.map { it.serving })
        assertEquals(before.foods, after.foods)
    }

    @Test fun movingAFoodChangesItsMealAndNothingThatChangedMeanwhile() {
        val commands = FoodTestData.commands()
        val entry = commands.logFood(roti.serving(), today, Meal.BREAKFAST)
        // It is in the hand while its amount changes.
        commands.updateFoodEntry(entry.copy(serving = roti.serving(count = 3.0)))
        val moved = commands.moveFoodEntry(entry.id, Meal.BREAKFAST, Meal.LUNCH)!!
        assertEquals(Meal.LUNCH to 3.0, moved.meal to moved.serving.count)
        assertNull("it is not at breakfast any more", commands.moveFoodEntry(entry.id, Meal.BREAKFAST, Meal.DINNER))
        commands.moveFoodEntry(entry.id, Meal.LUNCH, Meal.BREAKFAST)
        assertEquals(3.0, commands.data.value.nutrition.entries.single().serving.count, 0.0)
        commands.deleteFoodEntries(setOf(entry.id))
        assertNull(commands.moveFoodEntry(entry.id, Meal.BREAKFAST, Meal.LUNCH))
    }

    @Test fun aServingTakenOffAFoodKeepsTheWeightThatWasEaten() {
        val commands = FoodTestData.commands()
        val rice = commands.saveOwnFood(Food("rice", "Rice", Nutrients.of(130.0, 2.7, 28.0, .3), listOf(FoodMeasure("katori", 100.0), FoodMeasure("plate", 250.0))))
        commands.logFood(rice.serving(), today, Meal.LUNCH)
        commands.saveFoodEdit(rice.copy(measures = listOf(FoodMeasure("plate", 250.0))), setOf(today))
        assertEquals(100.0 to 130.0, commands.data.value.nutrition.entries.single().serving.let { it.grams to it.nutrients.kcal })
    }

    @Test fun anAmountThatNoLongerFitsItsServingStandsInGramsWithTheNewNumbers() {
        val commands = FoodTestData.commands()
        val pot = commands.saveOwnFood(Food("pot", "Stew", Nutrients.of(50.0, 3.0, 6.0, 1.0), listOf(FoodMeasure("pot", 1000.0))))
        commands.logFood(listOf(pot.serving(count = 6.0), pot.serving()), today, Meal.LUNCH)
        commands.saveFoodEdit(pot.copy(name = "Thin stew", per100g = Nutrients.of(40.0, 3.0, 5.0, .5), measures = listOf(FoodMeasure("pot", 2000.0))), setOf(today))
        val (six, one) = commands.data.value.nutrition.entries.map { it.serving }
        assertEquals("the same food in both", listOf("Thin stew", "Thin stew"), listOf(six.name, one.name))
        assertEquals(6000.0 to 2400.0, six.grams to six.nutrients.kcal)
        assertEquals(2000.0 to 800.0, one.grams to one.nutrients.kcal)
    }

    @Test fun myOwnVersionTakesThePlaceOfTheEntryItWasMadeFrom() {
        val commands = FoodTestData.commands()
        val (one, two) = commands.logFood(listOf(dal.serving(count = 2.0), dal.serving()), today, Meal.LUNCH)
        val edit = commands.saveFoodEdit(dal.copy(id = "my-dal", name = "My dal", recipe = null, per100g = Nutrients.of(50.0, 3.0, 6.0, 1.0)), setOf(today), one.id)
        val log = commands.data.value.nutrition
        assertEquals("my-dal" to 2.0, log.entries.first { it.id == one.id }.serving.let { it.foodId to it.count })
        assertEquals(two, log.entries.first { it.id == two.id })
        commands.undoFoodEdit(edit)
        assertTrue(commands.data.value.nutrition.foods.isEmpty())
        assertEquals(one.serving, commands.data.value.nutrition.entries.first { it.id == one.id }.serving)
    }

    @Test fun aRenamedServingOfMyOwnVersionBringsItsNewWeight() {
        val commands = FoodTestData.commands()
        val rice = Food("of:rice", "Rice", Nutrients.of(130.0, 2.7, 28.0, .3), listOf(FoodMeasure("katori", 100.0), FoodMeasure("plate", 250.0)))
        // "plate" is the name of another serving it already had, at another weight.
        for (name in listOf("bowl", "plate")) {
            val entry = commands.logFood(rice.serving(), today, Meal.LUNCH)
            val mine = LabelDraft.from(rice).copy(servingName = name, servingGrams = "150").build("mine-$name", rice)
            commands.saveFoodEdit(mine, setOf(today), entry.id, rice)
            assertEquals("1 $name" to 150.0, commands.data.value.nutrition.entries.first { it.id == entry.id }.serving.let { it.amountLabel() to it.grams })
        }
    }

    @Test fun numbersThatWhatWasEatenCannotHoldAreNotSaved() {
        val commands = FoodTestData.commands()
        val pot = commands.saveOwnFood(Food("pot", "Brine", Nutrients.of(0.0, 0.0, 0.0, 0.0), listOf(FoodMeasure("pot", 1000.0))))
        commands.logFood(pot.serving(count = 6.0), today, Meal.LUNCH)
        val salted = LabelDraft.from(pot).copy(servingGrams = "2000").with(Nutrient.SODIUM, "20000")
        assertTrue(salted.ready)
        val before = commands.data.value
        assertThrows(FoodTooDense::class.java) { commands.saveFoodEdit(salted.build("pot", pot), setOf(today)) }
        assertEquals("neither the food nor the day changed", before, commands.data.value)
    }

    @Test fun aRecipeOfYourOwnFollowsItsIngredients() {
        val commands = FoodTestData.commands()
        val less = dal.recipe!!.copy(items = dal.recipe!!.items.map { if (it.foodId == "of:ghee") it.copy(grams = 5.0) else it })
        val saved = commands.saveOwnFood(dal.copy(id = "my-dal", name = "My dal", recipe = less))
        assertEquals(FoodKind.MY_RECIPE, saved.kind)
        assertEquals(dal.per100g.kcal - 9 * 8.78 / 6, saved.per100g.kcal, .1)
    }

    @Test fun recentFoodsComeNewestFirstOnceEachWithTheirLastAmount() {
        val commands = FoodTestData.commands()
        assertTrue(commands.data.value.nutrition.recent(8).isEmpty())
        commands.logFood(roti.serving(count = 3.0), today.minusDays(2), Meal.LUNCH)
        commands.logFood(dal.serving(), today.minusDays(2), Meal.LUNCH)
        commands.logFood(chai.serving(), today.minusDays(1), Meal.BREAKFAST)
        commands.logFood(roti.serving(count = 2.0), today, Meal.DINNER)
        val log = commands.data.value.nutrition
        assertEquals(listOf("of:roti" to 2.0, "of:chai" to 1.0, "of:dal-tadka" to dal.serving().count), log.recent(8).map { it.foodId to it.count })
        assertEquals(listOf("of:roti", "of:chai"), log.recent(2).map { it.foodId })
    }

    @Test fun yesterdaysMealIsOfferedUntilSomethingIsLogged() {
        val commands = FoodTestData.commands()
        commands.logFood(listOf(roti.serving(count = 2.0), dal.serving()), today.minusDays(1), Meal.DINNER)
        val earlier = commands.data.value.nutrition.earlierMeal(Meal.DINNER, today)!!
        assertEquals(today.minusDays(1), earlier.date)
        val copies = commands.logFood(earlier.servings, today, Meal.DINNER)
        assertEquals(earlier.kcal, commands.data.value.nutrition.day(today).totals.kcal, 1e-9)
        assertNull(commands.data.value.nutrition.earlierMeal(Meal.DINNER, today))
        commands.deleteFoodEntries(copies.map { it.id }.toSet())
        assertNull("only within a week", commands.data.value.nutrition.earlierMeal(Meal.DINNER, today.plusDays(9)))
    }

    @Test fun everythingSurvivesABackup() {
        val commands = FoodTestData.commands()
        commands.logFood(dal.serving(count = 1.5, extraFatGrams = -4.5), today, Meal.LUNCH)
        commands.logFood(FoodServing.quick("Office lunch", Nutrients.of(650.0, 0.0, 0.0, 0.0)), today, Meal.LUNCH)
        commands.logFood(FoodTestData.packaged.first { it.byVolume }.serving(), today.minusMonths(2), Meal.SNACKS)
        commands.saveOwnFood(dal.copy(id = "my-dal", name = "My dal"))
        commands.saveMeal("Tiffin", listOf(roti.serving(count = 3.0), dal.serving()))
        commands.saveNutritionGoals(NutritionGoals(2100, 110, carbs = 240, fat = 65))
        val data = commands.data.value
        assertEquals(data, DataCodec.decode(DataCodec.encode(data)))
        assertEquals(data, DataCodec.decode(DataCodec.encode(data, pretty = false)))
    }

    @Test fun aStandInSurvivesABackupThatOlderVersionsCanStillRead() {
        val tindora = FoodTestData.food("tindora")
        assertEquals(FoodKind.STAND_IN, tindora.kind)
        val log = NutritionLog(entries = listOf(FoodEntry("one", FoodTestData.today, Meal.LUNCH, tindora.serving(), 1, 1)))
        val text = NutritionCodec.encode(log).toString()
        assertFalse("0.13 stops at a kind it does not know", "\"STAND_IN\"" in text)
        assertEquals(log, NutritionCodec.decode(JSONObject(text)))
    }

    @Test fun olderBackupsRestoreAndDamagedOnesAreRefused() {
        val old = JSONObject(DataCodec.encode(AppData())).apply { remove("nutrition"); getJSONObject("preferences").remove("foodTracking") }
        assertEquals(AppData(), DataCodec.decode(old))
        val commands = FoodTestData.commands()
        commands.logFood(roti.serving(), today, Meal.LUNCH)
        fun damaged(change: (JSONObject) -> Unit) = JSONObject(DataCodec.encode(commands.data.value))
            .also { change(it.getJSONObject("nutrition").getJSONArray("entries").getJSONObject(0)) }
        for (change in listOf<(JSONObject) -> Unit>({ it.put("grams", -1) }, { it.put("meal", "BRUNCH") }, { it.remove("name") },
            { it.getJSONArray("per100").put(0, JSONObject.NULL) }, { it.put("date", "yesterday") }))
            assertThrows(Exception::class.java) { DataCodec.decode(damaged(change)) }
    }

    @Test fun recordsFromBeforeANewNutrientReadAsUnknown() {
        val commands = FoodTestData.commands()
        commands.logFood(roti.serving(), today, Meal.LUNCH)
        val json = JSONObject(DataCodec.encode(commands.data.value))
        val values = json.getJSONObject("nutrition").getJSONArray("entries").getJSONObject(0).getJSONArray("per100")
        while (values.length() > 8) values.remove(values.length() - 1)
        assertNull(DataCodec.decode(json).nutrition.entries.single().serving.per100g[Nutrient.IRON])
    }

    @Test fun goalsAreOptionalAndNeverAggressive() {
        assertEquals(NutritionGoals(null, null), AppData().nutrition.goals)
        assertThrows(IllegalArgumentException::class.java) { NutritionGoals(kcal = 900) }
        assertEquals(1800, NutritionGoals(kcal = 1800).kcal)
    }

    @Test fun eachGoalStandsAloneAndNoneIsZero() {
        for (goals in listOf(NutritionGoals(protein = 120), NutritionGoals(carbs = 200), NutritionGoals(fat = 60), NutritionGoals(kcal = 2000), NutritionGoals(carbs = 200, fat = 60), NutritionGoals())) {
            val stored = NutritionCodec.encode(NutritionLog(goals = goals))
            assertEquals(goals, NutritionCodec.decode(JSONObject(stored.toString())).goals)
            Nutrient.entries.forEach { nutrient -> if (goals[nutrient] == null) assertTrue("$nutrient", stored.getJSONObject("goals").isNull(nutrient.name.lowercase())) }
        }
        for (wrong in listOf({ NutritionGoals(protein = 0) }, { NutritionGoals(carbs = 0) }, { NutritionGoals(fat = 0) }, { NutritionGoals(carbs = 1001) }, { NutritionGoals(fat = 501) }))
            assertThrows(IllegalArgumentException::class.java) { wrong() }
        assertNull("fibre has no goal", NutritionGoals(2000, 100, null, 200, 60)[Nutrient.FIBRE])
        val before = JSONObject("""{"kcal":2100,"protein":110}""")
        val old = NutritionCodec.encode(NutritionLog()).put("goals", before)
        assertEquals("a backup from before carbs and fat", NutritionGoals(2100, 110), NutritionCodec.decode(JSONObject(old.toString())).goals)
    }

    @Test fun mealsFollowTheIndianDay() {
        assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.SNACKS, Meal.DINNER, Meal.SNACKS),
            listOf(8, 13, 17, 21, 1).map { Meal.at(LocalTime.of(it, 30)) })
        assertNotEquals(Meal.at(LocalTime.of(18, 59)), Meal.at(LocalTime.of(19, 0)))
    }

    @Test fun aDaySaysWhatIsUnknownAndAWeekSkipsEmptyDays() {
        val commands = FoodTestData.commands()
        commands.logFood(roti.serving(count = 2.0), today, Meal.LUNCH)
        commands.logFood(FoodServing.quick("Samosa outside", Nutrients.of(280.0, 0.0, 0.0, 0.0)), today, Meal.SNACKS)
        val day = commands.data.value.nutrition.day(today)
        assertEquals(roti.per100g.kcal * .8 + 280, day.totals.kcal, 1e-6)
        assertEquals(1, day.totals.unknownIn(Nutrient.FIBRE))
        val week = commands.data.value.nutrition.week(today)
        assertEquals(7, week.size)
        assertEquals(1, week.count { it.second != null })
    }
}
