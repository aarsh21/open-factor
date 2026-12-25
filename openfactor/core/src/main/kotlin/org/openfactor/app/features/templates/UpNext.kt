package org.openfactor.app

/** The template to train next, with the last time it was trained. */
data class UpNext(val routine: Routine, val last: Workout?)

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
    val previous = latest.values.maxByOrNull { it.startedAt }?.templateId
    // A rest day (null) must never count as a match for an empty history.
    val split = if (previous == null) templateSplits.firstOrNull() else templateSplits.firstOrNull { previous in it.days }
    val order = split?.days?.filterNotNull()?.filter(byId::containsKey)?.distinct()?.takeIf { it.isNotEmpty() }
        ?: routines.map { it.id }
    val next = byId.getValue(order[(order.indexOf(previous) + 1) % order.size])
    return TemplateRotation(order, previous, UpNext(next, latest[next.id]))
}
