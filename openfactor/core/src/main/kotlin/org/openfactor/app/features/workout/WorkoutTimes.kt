package org.openfactor.app

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private const val MINUTE_MS = 60_000L

/** How long a workout may run past midnight before a clock time on the other day means that all of it moved. */
private const val ACROSS_MIDNIGHT_MS = 6 * 60 * MINUTE_MS

private fun LocalDate.at(time: LocalTime, zone: ZoneId) = atTime(time).atZone(zone).toInstant().toEpochMilli()
private fun Long.dayIn(zone: ZoneId) = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()
private fun Long.wholeMinute() = Math.floorDiv(this, MINUTE_MS) * MINUTE_MS

/** From one minute to the other, so the length is what the two clock times say. A pause that no longer fits in between was not one. */
fun Workout.between(start: Long, finish: Long): Workout {
    val from = start.wholeMinute()
    val to = finish.wholeMinute()
    require(from < to) { "A workout ends after it starts." }
    return copy(startedAt = from, finishedAt = to, pausedDurationMs = pausedDurationMs.takeIf { it < to - from } ?: 0)
}

/** The same clock times on another day. */
fun Workout.onDate(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Workout {
    val start = Instant.ofEpochMilli(startedAt).atZone(zone)
    val next = start.with(date).toInstant().toEpochMilli()
    return copy(startedAt = next, finishedAt = finishedAt?.plus(next - startedAt))
}

/** Started at [time], and finished when it was: the evening before if that is past midnight. Later than the finish, all of it moves. */
fun Workout.startingAt(time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): Workout {
    val start = startedAt.wholeMinute()
    val finish = (finishedAt ?: return this).wholeMinute()
    if (start.dayIn(zone).at(time, zone) == start) return this
    val day = finish.dayIn(zone)
    val before = day.minusDays(1).at(time, zone)
    return when {
        day.at(time, zone) < finish -> between(day.at(time, zone), finish)
        finish - before <= ACROSS_MIDNIGHT_MS -> between(before, finish)
        else -> start.dayIn(zone).at(time, zone).let { between(it, it + (finish - start).coerceAtLeast(MINUTE_MS)) }
    }
}

/** Finished at [time], and started when it was: past midnight if that is the next day. Earlier than the start, all of it moves. */
fun Workout.finishingAt(time: LocalTime, zone: ZoneId = ZoneId.systemDefault()): Workout {
    val start = startedAt.wholeMinute()
    val finish = (finishedAt ?: return this).wholeMinute()
    if (finish.dayIn(zone).at(time, zone) == finish) return this
    val day = start.dayIn(zone)
    val after = day.plusDays(1).at(time, zone)
    return when {
        day.at(time, zone) > start -> between(start, day.at(time, zone))
        after - start <= ACROSS_MIDNIGHT_MS -> between(start, after)
        else -> day.at(time, zone).let { between(it - (finish - start).coerceAtLeast(MINUTE_MS), it) }
    }
}

private fun Workout.withTimesOf(other: Workout) =
    copy(startedAt = other.startedAt, finishedAt = other.finishedAt, pausedDurationMs = other.pausedDurationMs)

/**
 * The times of [after] on the saved workout, if they are still those of [before]. An edit of the same workout that is
 * still open takes them along, unless it has times of its own.
 */
fun AppData.withWorkoutTimes(before: Workout, after: Workout): AppData {
    val saved = history.find { it.id == before.id } ?: return this
    if (saved != saved.withTimesOf(before)) return this
    val edit = pastWorkoutEdit?.takeIf { it.original.id == before.id }
    return copy(
        history = history.map { if (it.id == before.id) it.withTimesOf(after) else it },
        pastWorkoutEdit = edit?.let {
            PastWorkoutEdit(it.original.withTimesOf(after), if (it.edited == it.edited.withTimesOf(it.original)) it.edited.withTimesOf(after) else it.edited)
        } ?: pastWorkoutEdit,
    )
}

/** Undo is the same the other way round. */
fun WorkoutCommands.changeWorkoutTimes(before: Workout, after: Workout) = update { it.withWorkoutTimes(before, after) }
