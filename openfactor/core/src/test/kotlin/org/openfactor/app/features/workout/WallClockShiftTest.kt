package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class WallClockShiftTest {
    private val hour = 3_600_000L
    // Wall clock at 10:00 (epoch-ish), 5 minutes after boot.
    private val start = WallClockReading(wallMillis = 1_000 * hour, elapsedMillis = 300_000, bootCount = 7)
    private val workout = Workout(id = "w", name = "Push", startedAt = start.wallMillis - 30 * 60_000,
        restUntil = start.wallMillis + 90_000)

    private fun later(elapsed: Long, clockSet: Long = 0, boot: Int? = 7) =
        WallClockReading(start.wallMillis + elapsed + clockSet, start.elapsedMillis + elapsed, boot)

    @Test fun manualClockChangeMovesInstantsSoDurationsKeepTheirLength() {
        val anchor = start.anchorFor("w")
        // 10 seconds later the clock is set back an hour.
        val now = later(10_000, clockSet = -hour)
        assertEquals(-hour, anchor.jumpSince(now))
        val shifted = workout.inCurrentClockFrame(anchor, now)
        assertEquals(workout.elapsedSeconds(start.wallMillis + 10_000), shifted.elapsedSeconds(now.wallMillis))
        // 80 s of rest are left, not 61:20.
        assertEquals(80_000L, shifted.restUntil - now.wallMillis)
        // Set forward: rest does not end instantly and duration does not jump.
        val forward = later(10_000, clockSet = 2 * hour)
        val ahead = workout.inCurrentClockFrame(anchor, forward)
        assertEquals(80_000L, ahead.restUntil - forward.wallMillis)
        assertEquals(30 * 60L + 10, ahead.elapsedSeconds(forward.wallMillis))
    }

    @Test fun pausesClearedRestAndFinishedWorkoutsFollowTheirOwnRules() {
        val paused = workout.copy(pausedAt = start.wallMillis, restUntil = 0, pausedDurationMs = 60_000)
        val moved = paused.shiftedWallClock(-hour)
        assertEquals(start.wallMillis - hour, moved.pausedAt)
        assertEquals(0L, moved.restUntil)
        assertEquals(paused.elapsedSeconds(0), moved.elapsedSeconds(0))
        assertSame(paused, paused.shiftedWallClock(0))
        val finished = workout.copy(finishedAt = start.wallMillis)
        assertSame(finished, finished.shiftedWallClock(hour))
    }

    @Test fun driftRebootsAndOtherWorkoutsAreNeverShifted() {
        val anchor = start.anchorFor("w")
        // Ordinary time passing (and zone or DST changes, which leave epoch time alone): no jump.
        assertEquals(0L, anchor.jumpSince(later(hour)))
        assertNull(anchor.pendingShift("w", later(hour)))
        // An NTP nudge below the tolerance is drift.
        assertNull(anchor.pendingShift("w", later(hour, clockSet = 1_500)))
        assertEquals(-5_000L, anchor.pendingShift("w", later(hour, clockSet = -5_000)))
        // A reboot restarts the monotonic clock: the jump cannot be measured.
        assertNull(anchor.jumpSince(later(hour, clockSet = -hour, boot = 8)))
        assertNull(anchor.jumpSince(WallClockReading(start.wallMillis, 1_000, null)))
        // A different workout was written in the current frame.
        assertNull(anchor.pendingShift("other", later(hour, clockSet = -hour)))
        assertSame(workout, workout.inCurrentClockFrame(null, later(hour, clockSet = -hour)))
    }

    @Test fun anchorIsKeptForTheSameWorkoutAndReplacedOnNewWorkoutOrBoot() {
        val anchor = start.anchorFor("w")
        val jumped = later(10_000, clockSet = -hour)
        // A pending jump must survive ordinary publishes until it is applied.
        assertSame(anchor, anchor.refreshedFor("w", jumped))
        assertEquals(jumped.anchorFor("new"), anchor.refreshedFor("new", jumped))
        val rebooted = WallClockReading(start.wallMillis, 2_000, 8)
        assertEquals(rebooted.anchorFor("w"), anchor.refreshedFor("w", rebooted))
        assertNull(anchor.refreshedFor(null, jumped))
        assertEquals(jumped.anchorFor("w"), (null as WallClockAnchor?).refreshedFor("w", jumped))
        // After applying, the new anchor sees no further jump.
        assertNull(jumped.anchorFor("w").pendingShift("w", WallClockReading(jumped.wallMillis + 1_000, jumped.elapsedMillis + 1_000, 7)))
    }

    @Test fun commandShiftsOnlyTheMatchingActiveWorkoutAndIsNotAnEdit() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val commands = WorkoutCommands(AppData(active = workout), scope, write = {})
        commands.shiftActiveWallClock("other", -hour)
        assertEquals(workout, commands.data.value.active)
        commands.shiftActiveWallClock("w", -hour)
        val shifted = commands.data.value.active!!
        assertEquals(workout.startedAt - hour, shifted.startedAt)
        assertEquals(workout.restUntil - hour, shifted.restUntil)
        assertTrue(shifted.sameWorkAs(workout))
    }
}
