package org.openfactor.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.roundToInt

/** How much of the plane a step goal fills. */
internal fun stepShare(steps: Int) = (steps - STEP_GOALS.first).toFloat() / (STEP_GOALS.last - STEP_GOALS.first)
internal fun stepsAt(share: Float) = ((STEP_GOALS.first + share.coerceIn(0f, 1f) * (STEP_GOALS.last - STEP_GOALS.first)) / 500).roundToInt() * 500

/** Pixel sizes the arrangements share. [edge] is the stripe a plane leaves behind when it is not chosen. */
internal data class StageMeasures(val edge: Float, val floor: Float, val gap: Float, val rtl: Boolean)

/** How much of the Health Connect question is about reading. Sharing lies under it. */
internal const val HEALTH_READING = .58f

/** How much of the reading plane its own week may cut into. The words stay on the solid part below. */
private const val HEALTH_WEEK = .3f

/** How much of the training plane the week cuts into on the last page. */
internal const val READY_WEEK = .2f

/** What the planes show on the Health Connect question. [pull] is how far the reading plane leans out while it waits. */
internal data class HealthPlanes(
    val read: Boolean = false, val pull: Float = 0f, val week: List<Float?> = emptyList(),
    val shares: Boolean = true, val workouts: Boolean = false, val food: Boolean = false,
)

/** Where the planes go for each question. Pure geometry: the motion between two of these belongs to [SetupStage]. */
internal fun ProfileSetupDraft.shape(plane: Rect, window: Size, m: StageMeasures, leaving: Boolean, health: HealthPlanes = HealthPlanes(),
    steps: Float = stepShare(this.steps),
    /** Which half the flood on the way out belongs to. */ toFood: Boolean = !trains,
): StageShape {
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
        leaving -> if (!toFood) window0.strips() to Rect(0f, window.height, window.width, window.height) else upper.copy(bottom = upper.top).strips() to window0
        step == SetupStep.CHOOSE -> filled(upper, if (trains) 1f else 0f).strips() to filled(lower, if (eats) 1f else 0f)
        step == SetupStep.WEEK -> List(7) { day ->
            plane.strip(day).let { it.copy(right = if (day < 6) it.right - m.gap else it.right, top = if (day in days) it.top else it.bottom - m.floor) }
        } to nothing
        step == SetupStep.HEALTH -> if (!health.shares) read(plane) to nothing else read(plane.copy(bottom = out.top - m.gap)) to
            if (eats) filled(if (trains) out.copy(left = out.center.x) else out, if (health.food) 1f else 0f) else nothing
        // One plane that goes where the answer is: a stripe while there is none.
        step == SetupStep.AIM -> nothing.strips() to when (val row = aim?.ordinal) {
            null -> filled(plane, 0f)
            else -> plane.copy(top = plane.top + plane.height * row / BodyAim.entries.size, bottom = plane.top + plane.height * (row + 1) / BodyAim.entries.size)
        }
        step == SetupStep.MOVE -> nothing.strips() to filled(plane, steps)
        step == SetupStep.PLAN || step == SetupStep.WEIGHT && planning -> nothing.strips() to plane
        step == SetupStep.WEIGHT -> if (trains) plane.strips() to nothing else nothing.strips() to plane
        step == SetupStep.ASSIST -> nothing.strips() to plane
        // The chosen days still stand in the plane's own top edge, and the words keep to the solid part under them.
        else -> (if (!trains) nothing.strips() else (if (eats) upper else plane).let { area ->
            area.strips().mapIndexed { day, strip -> if (day in days || days.isEmpty()) strip else strip.copy(top = area.top + area.height * READY_WEEK) }
        }) to (if (!eats) nothing else if (trains) lower.copy(top = lower.top + m.gap) else plane)
    }
    val share = if (leaving || step != SetupStep.HEALTH || !health.shares || !trains) nothing
        else filled(if (eats) out.copy(right = out.center.x - m.gap) else out, if (health.workouts) 1f else 0f)
    fun Rect.side() = if (m.rtl) Rect(window.width - right, top, window.width - left, bottom) else this
    return StageShape(listOf(step, trains, eats, days, leaving, toFood, health, aim, steps), training.map { it.side() }, food.side(), share.side())
}
