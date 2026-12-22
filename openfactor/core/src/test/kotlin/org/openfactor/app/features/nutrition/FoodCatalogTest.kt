package org.openfactor.app

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodCatalogTest {
    private val catalog = FoodTestData.catalog

    @Test fun everyFoodCarriesItsSourceAndAHomeMeasure() {
        assertTrue(catalog.size > 650)
        assertEquals(catalog.size, catalog.distinctBy { it.id }.size)
        assertTrue(catalog.all { it.cite.isNotEmpty() && it.source.isNotEmpty() && it.measures.isNotEmpty() })
        assertTrue(FoodTestData.packaged.size > 9000)
        val (maker, volunteers) = FoodTestData.packaged.partition { it.kind == FoodKind.MAKER }
        assertTrue(volunteers.all { it.cite.length in 8..14 && it.kind == FoodKind.PACKAGED })
        assertTrue("a maker's label links to its page", maker.isNotEmpty() && maker.all { Regex("[a-z0-9.-]+\\.[a-z]+/.+").matches(it.cite) && it.source.startsWith("Read on 20") })
        assertEquals(FoodTestData.packaged.size, FoodTestData.packaged.distinctBy { it.id }.size)
    }

    @Test fun nothingInTheCatalogLooksMistyped() {
        // Alcohol and vinegar have calories of their own that no macro shows.
        assertEquals(setOf("beer", "spirits", "wine", "rice_beer", "toddy", "feni", "vinegar").map { "of:$it" }.toSet(), catalog.filter { it.per100g.energyLooksWrong() }.map { it.id }.toSet())
        assertTrue(catalog.all { it.per100g.protein + it.per100g.carbs + it.per100g.fat <= 101 })
    }

    @Test fun recipeCardsReproduceTheirOwnNumbers() {
        val recipes = catalog.filter { it.recipe != null }
        assertTrue(recipes.size > 300)
        for (food in recipes) {
            val worked = food.recipe!!.per100g()
            for (nutrient in Nutrient.entries) {
                val expected = food.per100g[nutrient]
                if (expected == null) assertNull("${food.id} $nutrient", worked[nutrient])
                else assertTrue("${food.id} $nutrient $expected ${worked[nutrient]}", abs(expected - worked[nutrient]!!) <= maxOf(.06, expected * .001))
            }
        }
    }

    @Test fun unknownIsNotZero() {
        assertNull(FoodTestData.food("toor").per100g[Nutrient.FIBRE])
        assertEquals(0.0, FoodTestData.food("sugar").per100g[Nutrient.PROTEIN]!!, 0.0)
        val totals = NutrientTotals(listOf(FoodTestData.food("toor").serving(), FoodTestData.food("banana").serving()))
        assertEquals(1, totals.unknownIn(Nutrient.FIBRE))
        assertTrue(totals[Nutrient.FIBRE] > 2)
        assertEquals(0, totals.unknownIn(Nutrient.KCAL))
    }

    @Test fun oilAndGheeCanBeAdjustedPerServing() {
        val dal = FoodTestData.food("dal-tadka")
        assertEquals(CookingFat.GHEE, dal.addedFat)
        val plain = dal.serving()
        val richer = dal.serving(extraFatGrams = CookingFat.GHEE.teaspoonGrams)
        assertEquals(39.5, richer.nutrients.kcal - plain.nutrients.kcal, .1)
        assertEquals("1 katori, 1 tsp more ghee", richer.amountLabel())
        val none = dal.serving(extraFatGrams = -500.0)
        assertEquals("never below zero", 0.0, none.nutrients.fat, 0.0)
        // The per gram numbers are the bundled records, not a second opinion.
        val ghee = FoodTestData.food("ghee").per100g
        assertEquals(ghee.kcal / 100, CookingFat.GHEE.kcal, .001)
        assertEquals(ghee[Nutrient.SATURATED_FAT]!! / 100, CookingFat.GHEE.saturated, .01)
        assertEquals(FoodTestData.food("oil").per100g[Nutrient.SATURATED_FAT]!! / 100, CookingFat.OIL.saturated, .01)
        assertEquals(FoodTestData.food("butter").per100g[Nutrient.SATURATED_FAT]!! / 100, CookingFat.BUTTER.saturated, .01)
    }

    @Test fun aSlipOnALabelIsNoticed() {
        assertFalse(Nutrients.of(340.0, 10.7, 75.7, 1.5, 10.4).energyLooksWrong())
        assertTrue("kJ typed as kcal", Nutrients.of(1423.0, 10.7, 75.7, 1.5, 10.4).energyLooksWrong())
    }

    @Test fun amountsReadTheWayPeopleSayThem() {
        val roti = FoodTestData.food("roti")
        assertEquals("2 rotis", roti.serving(count = 2.0).amountLabel())
        assertEquals("1½ katori", FoodTestData.food("dal-tadka").serving(count = 1.5).amountLabel())
        assertEquals("150 g", roti.serving(gramMeasure(false), 150.0).amountLabel())
        assertEquals("½", .5.portionNumber())
        assertEquals("0.33", .333.portionNumber())
        assertEquals("Calories only", FoodServing.quick("", Nutrients.of(300.0, 0.0, 0.0, 0.0)).amountLabel())
    }

    @Test fun everyCommonFoodExistsWithAHomeMeasure() {
        for (meal in Meal.entries) for (id in FoodCatalog.common(meal)) {
            val food = FoodTestData.catalog.singleOrNull { it.id == id }
            assertTrue("$id for $meal", food != null && food.measures.isNotEmpty() && food.state != "raw" || food!!.category in setOf("Fruit", "Dry fruit & nuts", "Dairy"))
        }
    }
}
