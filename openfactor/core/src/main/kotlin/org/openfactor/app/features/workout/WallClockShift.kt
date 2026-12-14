package org.openfactor.app

import kotlin.math.abs

/**
 * The active workout stores wall-clock instants (start, pause, rest deadline), which stay readable in
 * backups and history. A manual clock change would stretch or cut those durations, so the host keeps
 * an anchor: the wall clock's offset from a monotonic clock that only runs forward within one boot.
 * When that offset moves, the clock was set, and the workout's instants move by the same amount.
 * Time-zone and daylight-saving changes never move the offset (epoch time is zone-free).
 */
data class WallClockReading(val wallMillis: Long, val elapsedMillis: Long, val bootCount: Int? = null)

/** The clock frame the persisted [workoutId] was written in. */
data class WallClockAnchor(val workoutId: String, val offsetMillis: Long, val elapsedMillis: Long, val bootCount: Int? = null)

/** Below this, a difference is clock drift or an NTP nudge, not a change worth rewriting a workout for. */
const val WALL_CLOCK_JUMP_TOLERANCE_MS = 2_000L

fun WallClockReading.anchorFor(workoutId: String) = WallClockAnchor(workoutId, wallMillis - elapsedMillis, elapsedMillis, bootCount)

/** The monotonic clock restarts with the device; a jump across a reboot cannot be measured. */
fun WallClockAnchor.sameBoot(now: WallClockReading): Boolean =
    now.elapsedMillis >= elapsedMillis && (bootCount == null || now.bootCount == null || bootCount == now.bootCount)

/** How far the wall clock has been set since the anchor, or null when unmeasurable (another boot). */
fun WallClockAnchor.jumpSince(now: WallClockReading): Long? =
    if (!sameBoot(now)) null else (now.wallMillis - now.elapsedMillis) - offsetMillis

/** The shift still owed to [workoutId]'s stored instants, or null when there is none to apply. */
fun WallClockAnchor.pendingShift(workoutId: String, now: WallClockReading): Long? =
    if (this.workoutId != workoutId) null
    else jumpSince(now)?.takeIf { abs(it) >= WALL_CLOCK_JUMP_TOLERANCE_MS }

/**
 * The anchor to keep after the host published [workoutId]: unchanged for the same workout in the same
 * boot (a pending jump must survive until it is applied), a fresh one for a new workout or a new boot,
 * and none without an active workout.
 */
fun WallClockAnchor?.refreshedFor(workoutId: String?, now: WallClockReading): WallClockAnchor? = when {
    workoutId == null -> null
    this != null && this.workoutId == workoutId && sameBoot(now) -> this
    else -> now.anchorFor(workoutId)
}

/** Moves the session's wall-clock instants; elapsed time, pauses and the remaining rest are unchanged. */
fun Workout.shiftedWallClock(deltaMs: Long): Workout =
    if (deltaMs == 0L || finishedAt != null) this
    else copy(
        startedAt = startedAt + deltaMs,
        restUntil = if (restUntil > 0) restUntil + deltaMs else 0,
        pausedAt = pausedAt?.plus(deltaMs),
    )

/** The stored workout as it reads in the current clock frame, before the host has persisted the shift. */
fun Workout.inCurrentClockFrame(anchor: WallClockAnchor?, now: WallClockReading): Workout =
    anchor?.pendingShift(id, now)?.let(::shiftedWallClock) ?: this
