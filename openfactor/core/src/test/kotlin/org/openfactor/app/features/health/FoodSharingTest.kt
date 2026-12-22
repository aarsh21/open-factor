package org.openfactor.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodSharingTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private val now: Instant = today.atTime(21, 0).atZone(zone).toInstant()
    private val roti = FoodTestData.food("roti").serving(count = 2.0)
    private fun at(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun entry(id: String, date: LocalDate = today, meal: Meal = Meal.LUNCH, serving: FoodServing = roti, logged: Long = at(date, 13)) =
        FoodEntry(id, date, meal, serving, logged)
    private val on = FoodShareLedger().turnedOn(today)

    /** What the ledger says once every write and removal went through. */
    private fun FoodShareLedger.after(plan: FoodSharePlan) = copy(shared = shared - plan.remove.toSet() + plan.write.associate { it.entry.id to it.mark })
    private fun List<FoodEntry>.plan(ledger: FoodShareLedger) = NutritionLog(entries = this).planSharing(ledger, now, zone)

    @Test fun nothingLeavesWhileSharingIsOff() {
        assertTrue(listOf(entry("a")).plan(FoodShareLedger()).isEmpty)
        assertTrue("off keeps what was shared until it is removed on purpose",
            emptyList<FoodEntry>().plan(on.copy(shared = mapOf("a" to "x")).turnedOff()).isEmpty)
    }

    @Test fun sharingStartsTodayAndReachesBackOnlyWhenAsked() {
        val log = listOf(entry("old", today.minusDays(3)), entry("new"))
        assertEquals(listOf("new"), log.plan(on).write.map { it.entry.id })
        assertEquals(1, NutritionLog(entries = log).earlierThanShared(on))
        val everything = on.shareEarlier()
        assertEquals(listOf("old", "new"), log.plan(everything).write.map { it.entry.id })
        assertEquals(0, NutritionLog(entries = log).earlierThanShared(everything))
    }

    @Test fun aSecondSyncHasNothingToDo() {
        val log = listOf(entry("a"), entry("b", meal = Meal.DINNER))
        assertTrue(log.plan(on.after(log.plan(on))).isEmpty)
    }

    @Test fun editingRewritesTheSameRecordAndUndoPutsItBack() {
        val before = listOf(entry("a"))
        val ledger = on.after(before.plan(on))
        val edited = listOf(before[0].copy(serving = roti.copy(grams = 200.0), updatedAt = 99))
        val change = edited.plan(ledger)
        assertEquals(listOf("open-factor:food:a"), change.write.map { it.recordId })
        assertEquals(emptyList<String>(), change.remove)
        val undone = before.plan(ledger.after(change))
        assertEquals(ledger.shared.getValue("a"), undone.write.single().mark)
        for (other in listOf(before[0].copy(meal = Meal.DINNER), before[0].copy(date = today.minusDays(1)), before[0].copy(serving = roti.copy(name = "Phulka"))))
            assertEquals(1, listOf(other).plan(ledger).write.size)
        assertTrue("an edit that changes nothing said is not written again", listOf(before[0].copy(updatedAt = 5)).plan(ledger).isEmpty)
    }

    @Test fun deletedAndRestoredLogsLeaveNothingBehind() {
        val log = listOf(entry("a"), entry("b"))
        val ledger = on.after(log.plan(on))
        assertEquals(listOf("b"), log.take(1).plan(ledger).remove)
        val restored = listOf(entry("a"), entry("c")).plan(ledger)
        assertEquals(listOf("b"), restored.remove)
        assertEquals(listOf("c"), restored.write.map { it.entry.id })
    }

    @Test fun anInterruptedWriteIsRepeatedOrTakenBack() {
        val ledger = on.copy(shared = mapOf("a" to FoodShareLedger.PENDING))
        assertEquals(listOf("a"), listOf(entry("a")).plan(ledger).write.map { it.entry.id })
        assertEquals(listOf("a"), emptyList<FoodEntry>().plan(ledger).remove)
    }

    @Test fun tomorrowsFoodWaitsForTomorrow() {
        val planned = listOf(entry("a", today.plusDays(1), logged = now.toEpochMilli()))
        assertTrue(planned.plan(on).isEmpty)
        assertEquals("moved to tomorrow after it was shared", listOf("a"), planned.plan(on.copy(shared = mapOf("a" to "x"))).remove)
    }

    @Test fun eachFoodSitsInsideItsOwnDay() {
        assertEquals(at(today, 13), entry("a").eatenAt(now, zone).toEpochMilli())
        assertEquals("filled in a day later", at(today.minusDays(1), 20),
            entry("a", today.minusDays(1), Meal.DINNER, logged = at(today, 9)).eatenAt(now, zone).toEpochMilli())
        assertEquals("dinner logged for later today", now.minusSeconds(60),
            entry("a", meal = Meal.DINNER, logged = now.toEpochMilli()).eatenAt(now, zone))
        val midnight = today.atStartOfDay(zone).toInstant()
        assertEquals(midnight, entry("a", logged = midnight.toEpochMilli()).eatenAt(midnight.plusSeconds(5), zone))
        val late = entry("a", today.minusDays(1), logged = midnight.toEpochMilli() - 1).eatenAt(now, zone)
        assertEquals("ends before midnight", midnight.minusSeconds(60), late)
    }

    @Test fun whatIsUnknownIsNotSharedAsZero() {
        val quick = FoodServing.quick("Canteen lunch", Nutrients.of(600.0, 20.0, 0.0, 0.0))
        assertEquals(600.0, quick.known(Nutrient.KCAL)!!, 0.0)
        assertEquals(20.0, quick.known(Nutrient.PROTEIN)!!, 0.0)
        assertNull(quick.known(Nutrient.CARBS))
        assertNull(quick.known(Nutrient.SODIUM))
        val oil = FoodTestData.food("oil").serving()
        assertEquals("a measured zero is a fact", 0.0, oil.known(Nutrient.PROTEIN)!!, 0.0)
        val missing = FoodTestData.catalog.first { it.per100g[Nutrient.SUGARS] == null }.serving()
        assertNull(missing.known(Nutrient.SUGARS))
    }

    @Test fun theLedgerSurvivesARestart() {
        val ledger = on.copy(shared = mapOf("a" to "x", "b" to FoodShareLedger.PENDING), cleared = true)
        assertEquals(ledger, FoodShareLedger.decode(ledger.encode()))
        assertEquals(ledger.shareEarlier(), FoodShareLedger.decode(ledger.shareEarlier().encode()))
        assertNotEquals(ledger, FoodShareLedger())
    }
}
