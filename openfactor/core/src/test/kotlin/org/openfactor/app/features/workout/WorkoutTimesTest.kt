package org.openfactor.app

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset.UTC
import org.junit.Assert.*
import org.junit.Test

class WorkoutTimesTest {
    private fun at(text: String) = LocalDateTime.parse("2026-12-$text").toInstant(UTC).toEpochMilli()
    private fun workout(start: String, finish: String, paused: Long = 0) =
        Workout(id = "w", name = "Push", startedAt = at(start), finishedAt = at(finish), pausedDurationMs = paused)
    private fun Workout.times() = listOf(startedAt, finishedAt!!).map { LocalDateTime.ofEpochSecond(it / 1000, 0, UTC).toString().removePrefix("2026-12-") }
    private fun Workout.starts(time: String) = startingAt(LocalTime.parse(time), UTC).times()
    private fun Workout.finishes(time: String) = finishingAt(LocalTime.parse(time), UTC).times()

    @Test fun anEarlierStartKeepsTheFinishAndTheLengthIsWhatTheClockTimesSay() {
        val logged = workout("20T18:10:50", "20T18:20:10")
        assertEquals(listOf("20T17:20", "20T18:20"), logged.starts("17:20"))
        assertEquals(3600, logged.startingAt(LocalTime.of(17, 20), UTC).elapsedSeconds(0))
        assertEquals(listOf("20T18:10", "20T19:00"), logged.finishes("19:00"))
        assertEquals("choosing the time it says changes nothing", logged, logged.startingAt(LocalTime.of(18, 10), UTC))
        assertEquals(logged, logged.finishingAt(LocalTime.of(18, 20), UTC))
    }

    @Test fun aWorkoutCanRunPastMidnight() {
        val late = workout("21T00:10:00", "21T00:20:00")
        assertEquals(listOf("20T23:30", "21T00:20"), late.starts("23:30"))
        assertEquals(listOf("21T00:05", "21T00:20"), late.starts("00:05"))
        assertEquals(listOf("20T23:30", "21T00:45"), workout("20T23:30:00", "20T23:40:00").finishes("00:45"))
        // Back again on the first day.
        assertEquals(listOf("20T23:30", "20T23:50"), workout("20T23:30:00", "21T00:20:00").finishes("23:50"))
    }

    @Test fun anEndOnTheWrongSideOfTheOtherMovesAllOfIt() {
        val logged = workout("20T20:00:00", "20T20:10:00")
        assertEquals(listOf("20T17:50", "20T18:00"), logged.finishes("18:00"))
        assertEquals(listOf("20T21:15", "20T21:25"), logged.starts("21:15"))
        assertEquals("a workout of seconds still has a length", listOf("20T21:15", "20T21:16"), workout("20T20:00:05", "20T20:00:35").starts("21:15"))
    }

    @Test fun aPauseStaysUntilItNoLongerFits() {
        val paused = workout("20T18:00:00", "20T19:00:00", paused = 20 * 60_000)
        assertEquals(100 * 60L, paused.startingAt(LocalTime.of(17, 0), UTC).elapsedSeconds(0))
        // Paused, forgotten, and finished the next morning.
        val forgotten = workout("20T18:00:00", "21T09:00:00", paused = 14 * 3_600_000)
        assertEquals(3600, forgotten.finishingAt(LocalTime.of(19, 0), UTC).elapsedSeconds(0))
    }

    @Test fun undoRestoresTheTimesAndNothingThatWasDoneSince() {
        val before = workout("20T18:10:50", "20T18:20:10", paused = 30_000)
        val after = before.startingAt(LocalTime.of(17, 20), UTC)
        val other = before.copy(id = "other")
        val changed = AppData(history = listOf(other, before)).withWorkoutTimes(before, after)
        assertEquals(listOf(other, after), changed.history)
        val renamed = changed.withWorkoutName("w", "Chest")
        assertEquals(listOf(other, before.copy(name = "Chest")), renamed.withWorkoutTimes(after, before).history)
        val later = changed.withWorkoutTimes(after, after.finishingAt(LocalTime.of(19, 0), UTC))
        assertEquals("times changed again stay", later, later.withWorkoutTimes(after, before))
    }

    @Test fun anOpenEditTakesTheTimesAlongUnlessItHasItsOwn() {
        val before = workout("20T18:10:00", "20T18:20:00")
        val after = before.startingAt(LocalTime.of(17, 20), UTC)
        fun edited(draft: Workout) = AppData(history = listOf(before), pastWorkoutEdit = PastWorkoutEdit(before, draft)).withWorkoutTimes(before, after).pastWorkoutEdit
        assertEquals(PastWorkoutEdit(after, after.copy(notes = "Slow")), edited(before.copy(notes = "Slow")))
        val own = before.startingAt(LocalTime.of(16, 0), UTC)
        assertEquals(PastWorkoutEdit(after, own), edited(own))
    }
}
