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

    @Test fun aRecipeOfYourOwnFollowsItsIngredients() {
        val commands = FoodTestData.commands()
        val less = dal.recipe!!.copy(items = dal.recipe!!.items.map { if (it.foodId == "of:ghee") it.copy(grams = 5.0) else it })
        val saved = commands.saveOwnFood(dal.copy(id = "my-dal", name = "My dal", recipe = less))
        assertEquals(FoodKind.MY_RECIPE, saved.kind)
        assertEquals(dal.per100g.kcal - 9 * 8.78 / 6, saved.per100g.kcal, .1)
    }

    @Test fun usualsFollowTheMealRecencyAndWhatIsAlreadyLogged() {
        val commands = FoodTestData.commands()
        for (day in 1L..10L) {
            commands.logFood(chai.serving(), today.minusDays(day), Meal.BREAKFAST)
            commands.logFood(roti.serving(count = 2.0), today.minusDays(day), Meal.LUNCH)
        }
        commands.logFood(dal.serving(), today.minusDays(3), Meal.LUNCH)
        commands.logFood(FoodTestData.food("samosa").serving(), today.minusDays(200), Meal.LUNCH)
        val log = commands.data.value.nutrition
        assertEquals(listOf("of:roti", "of:chai", "of:dal-tadka"), log.usuals(Meal.LUNCH, today).map { it.foodId })
        assertEquals("the usual amount", 2.0, log.usuals(Meal.LUNCH, today).first().count, 1e-9)
        commands.logFood(roti.serving(count = 2.0), today, Meal.LUNCH)
        assertFalse(commands.data.value.nutrition.usuals(Meal.LUNCH, today).any { it.foodId == "of:roti" })
        assertTrue(commands.data.value.nutrition.usuals(Meal.DINNER, today).any { it.foodId == "of:roti" })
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
        commands.saveNutritionGoals(NutritionGoals(2100, 110))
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
