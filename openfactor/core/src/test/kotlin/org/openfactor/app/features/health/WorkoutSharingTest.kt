package org.openfactor.app

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSharingTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private val now: Instant = today.atTime(21, 0).atZone(zone).toInstant()
    private val on = ShareLedger().turnedOn(today)
    private val done = LoggedSet(id = "s", weightKg = 60.0, reps = 8, completed = true)
    private fun at(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun workout(id: String, date: LocalDate = today, minutes: Int = 50, set: LoggedSet = done) = Workout(id, "Upper A",
        at(date, 18), at(date, 18) + minutes * 60_000L, listOf(SessionExercise(id = "e", exerciseId = "bench", sets = listOf(set))))
    private fun List<Workout>.plan(ledger: ShareLedger = on, at: Instant = now) = SharedWorkout.plan(this, ledger, at, zone)
    private fun List<Workout>.ids(ledger: ShareLedger = on) = plan(ledger).write.map { it.id }
    private fun ShareLedger.after(plan: SharePlan<*>) = copy(shared = shared - plan.remove.toSet() + plan.write.associate { it.id to it.mark })

    @Test fun onlyWorkoutsThatHappenedAreShared() {
        assertEquals(listOf("a"), listOf(workout("a")).ids())
        assertTrue(listOf(workout("a")).plan(ShareLedger()).isEmpty)
        assertTrue("still going", listOf(workout("a").copy(finishedAt = null)).plan().isEmpty)
        assertTrue("nothing was done", listOf(workout("a", set = done.copy(completed = false))).plan().isEmpty)
        assertTrue("no known length", listOf(workout("a", minutes = 0)).plan().isEmpty)
        assertTrue("paused from start to end", listOf(workout("a").copy(pausedDurationMs = 50 * 60_000L)).plan().isEmpty)
        val later = listOf(workout("a", minutes = 240))
        assertTrue("moved to today with an end that has not come yet", later.plan().isEmpty)
        assertEquals(1, later.plan(at = now.plusSeconds(3_600)).write.size)
    }

    @Test fun sharingStartsTodayAndReachesBackOnlyWhenAsked() {
        val history = listOf(workout("new"), workout("old", today.minusDays(200)), workout("empty", today.minusDays(9), 0))
        assertEquals(listOf("new"), history.ids())
        assertEquals("only what can be shared is offered", 1, SharedWorkout.earlier(history, on, now, zone))
        assertEquals(listOf("new", "old"), history.ids(on.shareEarlier()))
        assertEquals(0, SharedWorkout.earlier(history, on.shareEarlier(), now, zone))
    }

    @Test fun theRecordFollowsWhatItSays() {
        val before = listOf(workout("a"))
        val ledger = on.after(before.plan())
        assertTrue("again", before.plan(ledger).isEmpty)
        for (edited in listOf(before[0].copy(name = "Push"), before[0].copy(finishedAt = at(today, 19)), before[0].onDate(today.minusDays(2), zone),
            before[0].copy(pausedDurationMs = 60_000), workout("a", set = LoggedSet(durationSeconds = 60.0, completed = true))))
            assertEquals("a", listOf(edited).plan(ledger).write.single().id)
        for (same in listOf(before[0].copy(notes = "Slept badly"), workout("a", set = done.copy(weightKg = 62.5)), before[0].copy(gymId = "home")))
            assertTrue("what is not shared does not rewrite it", listOf(same).plan(ledger).isEmpty)
        assertEquals(listOf("a"), emptyList<Workout>().plan(ledger).remove)
        assertEquals("resumed or emptied", listOf("a"), listOf(before[0].copy(finishedAt = null)).plan(ledger).remove)
        val restored = listOf(workout("b")).plan(ledger)
        assertEquals(listOf("a") to listOf("b"), restored.remove to restored.write.map { it.id })
    }

    @Test fun aSessionIsAsLongAsTheWorkoutSays() {
        assertEquals(at(today, 18, 50), workout("a").sessionEnd())
        val paused = workout("a").copy(pausedDurationMs = 10 * 60_000L)
        assertEquals(at(today, 18, 40), paused.sessionEnd())
        assertEquals(paused.elapsedSeconds(0), (paused.sessionEnd() - paused.startedAt) / 1_000)
    }

    @Test fun strengthMeansRepsOrWeight() {
        assertTrue(workout("a").liftedOrRepeated())
        assertTrue(workout("a", set = LoggedSet(reps = 12, completed = true)).liftedOrRepeated())
        assertFalse("a run", workout("a", set = LoggedSet(durationSeconds = 1_800.0, distanceMeters = 5_000.0, completed = true)).liftedOrRepeated())
        assertFalse("only planned", workout("a", set = done.copy(completed = false)).liftedOrRepeated())
    }

    @Test fun foodAndWorkoutsNeverShareARecord() {
        assertEquals("open-factor:workout:a", SharedWorkout.recordId("a"))
        assertEquals("open-factor:food:a", SharedFood.recordId("a"))
    }
}
