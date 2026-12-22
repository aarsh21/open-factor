package org.openfactor.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/** Pixel sizes the arrangements share. [edge] is the stripe a plane leaves behind when it is not chosen. */
internal data class StageMeasures(val edge: Float, val floor: Float, val gap: Float, val rtl: Boolean)

/** How much of the Health Connect question is about reading. Sharing lies under it. */
internal const val HEALTH_READING = .58f

/** How much of the reading plane its own week may cut into. The words stay on the solid part below. */
private const val HEALTH_WEEK = .3f

/** What the planes show on the Health Connect question. [pull] is how far the reading plane leans out while it waits. */
internal data class HealthPlanes(
    val read: Boolean = false, val pull: Float = 0f, val week: List<Float?> = emptyList(),
    val shares: Boolean = true, val workouts: Boolean = false, val food: Boolean = false,
)

/** Where the planes go for each question. Pure geometry: the motion between two of these belongs to [SetupStage]. */
internal fun ProfileSetupDraft.shape(plane: Rect, window: Size, m: StageMeasures, practice: Practice, leaving: Boolean, health: HealthPlanes = HealthPlanes(), assist: Float = 0f): StageShape {
    val nothing = Rect(plane.left, plane.bottom, plane.right, plane.bottom)
    fun filled(area: Rect, share: Float) = area.copy(right = area.left + m.edge + (area.width - m.edge) * share.coerceIn(0f, 1f))
    val upper = plane.copy(bottom = plane.center.y)
    val lower = plane.copy(top = plane.center.y)
    // The strips stand shoulder to shoulder and only their tops part, each to its own day.
    fun read(area: Rect): List<Rect> {
        if (!health.read) return filled(area, health.pull).strips()
        val sky = if (health.week.isEmpty()) 0f else area.height * HEALTH_WEEK
        return area.strips().mapIndexed { day, strip -> strip.copy(top = area.top + sky - (health.week.getOrNull(day)?.let { (it * sky).coerceAtLeast(m.floor) } ?: 0f)) }
    }
    val out = plane.copy(top = plane.top + plane.height * HEALTH_READING)
    val window0 = Rect(0f, 0f, window.width, window.height)
    val (training, food) = when {
        leaving -> if (trains) window0.strips() to Rect(0f, window.height, window.width, window.height) else nothing.strips() to window0
        step == SetupStep.CHOOSE -> filled(upper, if (trains) 1f else 0f).strips() to filled(lower, if (eats) 1f else 0f)
        step == SetupStep.WEEK -> List(7) { day ->
            plane.strip(day).let { it.copy(right = if (day < 6) it.right - m.gap else it.right, top = if (day in days) it.top else it.bottom - m.floor) }
        } to nothing
        step == SetupStep.HEALTH -> if (!health.shares) read(plane) to nothing else read(plane.copy(bottom = out.top - m.gap)) to
            if (eats) filled(if (trains) out.copy(left = out.center.x) else out, if (health.food) 1f else 0f) else nothing
        step == SetupStep.WEIGHT -> if (trains) plane.strips() to nothing else nothing.strips() to plane
        step == SetupStep.ASSIST -> nothing.strips() to filled(plane, assist)
        else -> {
            fun share(logged: Boolean, pull: Float) = if (logged) 1f else pull
            (if (trains) filled(if (eats) upper else plane, share(practice.set, practice.setPull)).strips() else nothing.strips()) to
                (if (eats) filled(if (trains) lower else plane, share(practice.food, practice.foodPull)) else nothing)
        }
    }
    val share = if (leaving || step != SetupStep.HEALTH || !health.shares || !trains) nothing
        else filled(if (eats) out.copy(right = out.center.x - m.gap) else out, if (health.workouts) 1f else 0f)
    fun Rect.side() = if (m.rtl) Rect(window.width - right, top, window.width - left, bottom) else this
    return StageShape(listOf(step, trains, eats, days, practice.set, practice.food, practice.released, leaving, health, assist), training.map { it.side() }, food.side(), share.side())
}
