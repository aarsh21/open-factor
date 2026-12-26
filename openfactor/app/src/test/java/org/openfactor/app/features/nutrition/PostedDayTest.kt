package org.openfactor.app

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PostedDayTest {
    private val date = LocalDate.of(2026, 12, 20)
    private val quick = FoodServing.quick("Tea", Nutrients(listOf(21.0) + List(Nutrient.entries.size - 1) { null }))
    private val dal = Food("private-id", "Dal", Nutrients.of(144.0, 8.5, 18.0, 0.0), kind = FoodKind.AI, cite = "private-cite").serving(count = 2.0)

    private fun logged(serving: FoodServing, meal: Meal = Meal.LUNCH) = FoodEntry("private-log", date, meal, serving, 123456789)
    private fun posted(vararg entries: FoodEntry) = NutritionLog(entries.toList()).day(date).posted()!!

    @Test fun aBlankDayAndARecordedZeroAreDifferent() {
        assertNull(NutritionLog().day(date).posted())
        val drinks = posted(logged(quick.copy(per100g = Nutrients.Zero)))
        assertEquals("0", drinks.kcal)
        assertNull(drinks.estimate)
        assertFalse(FoodStyle.RIBBONS in drinks.styles)
        // Legacy quick adds stored missing macros as zeros. On a measured food those zeros are real.
        assertEquals("–", drinks.macros.first().amount)
        val water = posted(logged(Food("water", "Water", Nutrients.Zero).serving()))
        assertEquals(List(4) { "0 g" }, water.macros.map { it.amount })
        assertFalse(FoodStyle.RIBBONS in water.styles)
        assertTrue(FoodStyle.CITRUS in drinks.styles)
        assertTrue(FoodStyle.TIFFIN in drinks.styles)
    }

    @Test fun anEarlierDayUsesItsOwnServingsAndOnlyTheReceiptNamesThem() {
        val day = posted(logged(dal), logged(quick, Meal.BREAKFAST), logged(dal.copy(name = "Outside")).copy(date = date.plusDays(1)))
        assertEquals("Sun 20 Dec 2026", day.date)
        assertEquals("309", day.kcal)
        assertEquals(listOf("Breakfast", "Lunch"), day.meals.map { it.name })
        assertEquals(listOf("17 g+", "36 g+", "0 g+", "–"), day.macros.map { it.amount })
        assertEquals(FoodStyle.entries, day.styles)
        for (style in day.styles) {
            val words = day.spoken(style)
            assertTrue("AI estimate" in words)
            assertFalse("Outside" in words || "private" in words || "123456789" in words)
            assertEquals(style == FoodStyle.RECEIPT, "Dal" in words)
            assertEquals(style == FoodStyle.RECEIPT, "Tea" in words)
        }
        assertTrue("Fibre not stated" in day.spoken(FoodStyle.CITRUS))
        assertTrue("Protein 17 grams, partial total" in day.spoken(FoodStyle.RIBBONS))
        assertTrue("Dal, AI estimate, 288 kcal" in day.spoken(FoodStyle.RECEIPT))
        assertEquals(listOf("17 g", "36 g", "0 g", "–"), posted(logged(dal)).macros.map { it.amount })
    }

    @Test fun quickCaloriesDoNotMakeUpMacros() {
        val day = posted(logged(quick))
        assertNull(day.estimate)
        assertTrue(day.macros.all { it.amount == "–" })
        assertFalse(FoodStyle.RIBBONS in day.styles)
        assertFalse("grams" in day.spoken(FoodStyle.CITRUS))
    }

    @Test fun allMealsStillFitOnALongReceiptAndTotalsIncludeTheRest() {
        val entries = List(100) { logged(quick, Meal.BREAKFAST) } + Meal.entries.drop(1).map { logged(dal, it) }
        val day = NutritionDay(date, entries).posted()!!
        assertEquals("2,964", day.kcal)
        assertEquals(20, day.receipt.size)
        assertEquals(Meal.entries.map { it.label }, day.receipt.filter { it.heading }.map { it.name })
        assertEquals("and 88 more", day.receipt.single { it.energy == null }.name)
        assertEquals(3, day.receipt.count { it.ai })
    }
}
