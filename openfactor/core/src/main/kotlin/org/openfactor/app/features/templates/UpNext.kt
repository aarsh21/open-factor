package org.openfactor.app

/** The template to train next, with the last time it was trained. */
data class UpNext(val routine: Routine, val last: Workout?)

/**
 * Templates are a rotation. Whichever was trained most recently, the one after it is next; a saved
 * split supplies the order (and only its own days) when that template belongs to one. Workouts that
 * did not come from a template say nothing about the rotation, so they never move it.
 */
fun AppData.upNext(): UpNext? {
    val byId = routines.associateBy { it.id }
    if (byId.isEmpty()) return null
    val latest = history.filter { it.routineId in byId && it.completedSets() > 0 }.groupBy { it.routineId }
        .mapValues { (_, saved) -> saved.maxBy { it.startedAt } }
    val previous = latest.values.maxByOrNull { it.startedAt }?.routineId
    val split = templateSplits.firstOrNull { previous in it.days } ?: templateSplits.firstOrNull().takeIf { previous == null }
    val order = split?.days?.filterNotNull()?.filter(byId::containsKey)?.distinct()?.takeIf { it.isNotEmpty() }
        ?: routines.map { it.id }
    val next = byId.getValue(order[(order.indexOf(previous) + 1) % order.size])
    return UpNext(next, latest[next.id])
}
