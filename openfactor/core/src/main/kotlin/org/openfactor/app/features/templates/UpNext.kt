package org.openfactor.app

/** The template to train next, with the last time it was trained, and the day of a split it is there for. */
data class UpNext(val routine: Routine, val last: Workout?, val splitId: String? = null, val day: Int = 0)

/**
 * Templates are a rotation. Whichever was trained most recently, the one after it is next; a saved
 * split supplies the order (and only its own days) when that template belongs to one. Workouts that
 * did not come from a template say nothing about the rotation, so they never move it.
 */
fun AppData.upNext(): UpNext? = rotation()?.next

data class TemplateRotation(val order: List<String>, val previous: String?, val next: UpNext)

fun AppData.rotation(): TemplateRotation? {
    val byId = routines.associateBy { it.id }
    if (byId.isEmpty()) return null
    val latest = LinkedHashMap<String?, Workout>()
    for (saved in history) if (saved.templateId in byId) {
        val known = latest[saved.templateId]
        if ((known == null || saved.startedAt > known.startedAt) && saved.completedSets() > 0) latest[saved.templateId] = saved
    }
    val last = latest.values.maxByOrNull { it.startedAt }
    val previous = last?.templateId
    /** The days of the week there is a template for. */
    fun TemplateSplit.places() = days.indices.filter { days[it] in byId }.takeIf { it.isNotEmpty() }
    fun TemplateSplit.upNext(day: Int) = byId.getValue(checkNotNull(days[day])).let { UpNext(it, latest[it.id], id, day) }
    // A rest day (null) must never count as a match for an empty history.
    // A split that was just chosen begins at its first day, unless they are in the middle of it already.
    templateSplits.firstOrNull { it.id == nextSplitId && (previous == null || previous !in it.days) }?.let { chosen ->
        val places = chosen.places() ?: return@let
        return TemplateRotation(places.map { checkNotNull(chosen.days[it]) }, null, chosen.upNext(places.first()))
    }
    // They said which day it was when they started it, unless that day has become another one since.
    val started = splitPlace?.takeIf { place -> last != null && place.workoutId == last.id && templateSplits.any { it.id == place.splitId && it.days.getOrNull(place.day) == previous } }
    val split = if (previous == null) templateSplits.firstOrNull() else templateSplits.firstOrNull { it.id == nextSplitId }
        ?: templateSplits.firstOrNull { it.id == started?.splitId } ?: templateSplits.firstOrNull { previous in it.days }
    val places = split?.places()
    val order = places?.map { checkNotNull(split.days[it]) } ?: routines.map { it.id }
    val at = if (started != null && started.splitId == split?.id) split.days.take(started.day).count { it in byId } else place(previous, order)
    val then = (at + 1) % order.size
    return TemplateRotation(order, previous, if (places != null) split.upNext(places[then]) else UpNext(byId.getValue(order[then]), latest[order[then]]))
}

/** Where in [order] they are. A workout that comes round twice in a week is told apart by what was done before it. */
private fun AppData.place(previous: String?, order: List<String>): Int {
    val places = order.indices.filter { order[it] == previous }
    if (places.size < 2) return places.firstOrNull() ?: -1
    val known = order.toHashSet()
    val done = history.filter { it.templateId in known && it.completedSets() > 0 }.sortedByDescending { it.startedAt }.take(order.size).map { it.templateId }
    return places.maxBy { place -> done.indices.takeWhile { back -> order[Math.floorMod(place - back, order.size)] == done[back] }.size }
}
