package org.openfactor.app

import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LarpDataTest {
    private val today = LocalDate.of(2026, 1, 2)
    private val exercises = DataCodec.catalog(File("src/main/assets/catalog.json").readText())
    private val foods = FoodCatalog.parse(File("src/main/assets/foods/catalog.tsv").readText())
    private val sample = larpData(today, exercises, foods, GymProfile(name = "Test gym"))

    @Test fun historyMatchesThePlanAndHasProgressiveWarmupsToRepeat() {
        assertNull(sample.active)
        assertEquals("Push", sample.upNext()?.routine?.name)
        assertEquals(39, sample.history.size)
        assertEquals(today.minusDays(1), sample.history.first().localDate())
        assertTrue(sample.history.zipWithNext().all { (later, earlier) -> later.startedAt > earlier.finishedAt!! })
        for (routine in sample.routines) {
            assertNull(routine.validationError(exercises))
            val workouts = sample.history.filter { it.routineId == routine.id }
            assertEquals(13, workouts.size)
            assertTrue(workouts.all { it.exercises.map(SessionExercise::exerciseId) == routine.exerciseIds })
            val warmups = workouts.map { it.exercises.first().sets.takeWhile(LoggedSet::warmup) }
            assertTrue(warmups.all { rows -> rows.size >= 2 && rows.all { it.completed && it.reps != null } &&
                rows.zipWithNext().all { (a, b) -> a.weightKg!! < b.weightKg!! } })
            assertTrue(warmups.map { rows -> rows.map { it.weightKg } }.distinct().size > 2)
            assertTrue(workouts.first().volumeKg() > workouts.last().volumeKg())
        }
    }

    @Test fun foodAndTrendsCrossTheYearBoundaryWithRealServingSizes() {
        sample.healthConnect.validate()
        assertEquals(30, sample.healthConnect.dailySteps.size)
        assertEquals(today, sample.scaleWeights.last().date)
        assertTrue(sample.scaleWeights.first().weightKg > sample.scaleWeights.last().weightKg)
        sample.bodyMeasurements.forEach { it.validate() }
        assertTrue(sample.bodyMeasurements.size >= 6)
        val log = sample.nutrition
        assertTrue(log.meals.isNotEmpty())
        val byId = foods.associateBy { it.id }
        assertEquals(42, log.entries.map { it.date }.distinct().size)
        assertTrue(log.entries.all { entry -> byId[entry.serving.foodId]?.serving(count = entry.serving.count) == entry.serving })
        assertTrue(log.week(today).all { it.second != null })
        assertEquals(2, log.day(today).entries.map { it.meal }.distinct().size)
        assertEquals(Meal.entries.toSet(), log.day(today.minusDays(1)).entries.map { it.meal }.toSet())
        assertTrue(log.day(today.minusDays(1)).totals.kcal > log.day(today).totals.kcal)
    }
}
