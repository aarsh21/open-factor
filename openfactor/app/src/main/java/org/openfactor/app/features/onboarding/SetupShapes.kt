package org.openfactor.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/** Pixel sizes the arrangements share. [edge] is the stripe a plane leaves behind when it is not chosen. */
internal data class StageMeasures(val edge: Float, val floor: Float, val gap: Float, val rtl: Boolean)

/** Where both planes go for each question. Pure geometry: the motion between two of these belongs to [SetupStage]. */
internal fun ProfileSetupDraft.shape(plane: Rect, window: Size, m: StageMeasures, practice: Practice, leaving: Boolean): StageShape {
    val nothing = Rect(plane.left, plane.bottom, plane.right, plane.bottom)
    fun filled(area: Rect, share: Float) = area.copy(right = area.left + m.edge + (area.width - m.edge) * share.coerceIn(0f, 1f))
    val upper = plane.copy(bottom = plane.center.y)
    val lower = plane.copy(top = plane.center.y)
    val window0 = Rect(0f, 0f, window.width, window.height)
    val (training, food) = when {
        leaving -> if (trains) window0.strips() to Rect(0f, window.height, window.width, window.height) else nothing.strips() to window0
        step == SetupStep.CHOOSE -> filled(upper, if (trains) 1f else 0f).strips() to filled(lower, if (eats) 1f else 0f)
        step == SetupStep.WEEK -> List(7) { day ->
            plane.strip(day).let { it.copy(right = if (day < 6) it.right - m.gap else it.right, top = if (day in days) it.top else it.bottom - m.floor) }
        } to nothing
        step == SetupStep.WEIGHT -> if (trains) plane.strips() to nothing else nothing.strips() to plane
        else -> {
            fun share(logged: Boolean, pull: Float) = if (logged) 1f else pull
            (if (trains) filled(if (eats) upper else plane, share(practice.set, practice.setPull)).strips() else nothing.strips()) to
                (if (eats) filled(if (trains) lower else plane, share(practice.food, practice.foodPull)) else nothing)
        }
    }
    fun Rect.side() = if (m.rtl) Rect(window.width - right, top, window.width - left, bottom) else this
    return StageShape(listOf(step, trains, eats, days, practice.set, practice.food, practice.released, leaving), training.map { it.side() }, food.side())
}
