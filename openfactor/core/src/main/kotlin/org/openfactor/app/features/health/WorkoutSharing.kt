package org.openfactor.app

import java.time.Instant
import java.time.ZoneId

object SharedWorkout : Shareable<List<Workout>, Workout> {
    /** Finished, with something done in it and a length: a session needs both, and neither is ever made up. */
    override fun ready(log: List<Workout>, now: Instant, zone: ZoneId): List<Workout> = log.filter { workout ->
        val finished = workout.finishedAt
        finished != null && finished <= now.toEpochMilli() && workout.elapsedSeconds(finished) > 0 && workout.completedSets() > 0
    }
    override fun id(item: Workout) = item.id
    override fun date(item: Workout, zone: ZoneId) = Instant.ofEpochMilli(item.startedAt).atZone(zone).toLocalDate()
    override fun said(item: Workout) = listOf(item.name, item.startedAt, item.sessionEnd(), item.liftedOrRepeated())
    override fun recordId(id: String) = "open-factor:workout:$id"
}

/** Time spent paused comes off the end, so the session is as long there as the workout is here. */
fun Workout.sessionEnd(): Long = startedAt + elapsedSeconds(startedAt) * 1_000

/** Reps or weight make it strength training. Only time or distance could be a run, a stretch or a plank. */
fun Workout.liftedOrRepeated(): Boolean = exercises.any { exercise ->
    exercise.sets.any { it.completed && ((it.reps ?: 0) > 0 || (it.weightKg ?: 0.0) > 0) }
}
