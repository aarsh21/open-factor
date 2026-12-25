package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Fewer sets than this make no ribs. */
internal const val FLUTES = 4

/** How much of the glass every set takes: its share of what was lifted. Where one of them had no weight only its reps can be compared, and one that was not counted is as wide as most. */
internal fun flutes(sets: List<PostedSet>): List<Float> {
    val lifted = sets.map { set -> set.weightKg?.let { (it * set.all).toFloat() }?.takeIf { it > 0 } }
    val reps = sets.map { it.all.toFloat() }
    val usual = reps.filter { it > 0 }.let { if (it.isEmpty()) 1f else it.average().toFloat() }
    val shares = if (null in lifted) reps.map { if (it > 0) it else usual } else lifted.map { it!! }
    return shares.map { it / shares.sum() }
}

/** How strongly the glass bends, and how much light and shadow stands on every rib. */
private class Pane(val bend: Float, /** The most a rib shows beside itself, in dp: more than this and a face is there twice, and a digit. */ val beside: Float, val shadow: Float, val light: Float, val seam: Float)

/** Ribbed glass over the whole picture: a rib for every set, in order, and a darker edge where the next exercise starts. Behind it is their photo, or everything that was lifted. */
@Composable
internal fun GlassCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Box(Modifier.fillMaxSize().background(ground.colour)) {
    val story = shape == ShareShape.STORY
    val photo = ground.photo != null
    val type = LocalContext.current.let { remember(it) { StretchedType(it) } }
    val pane = if (photo) Pane(2.1f, 28f, .38f, .2f, .5f) else if (ground.dark) Pane(1.9f, 16f, .5f, .07f, .9f) else Pane(1.9f, 16f, .16f, .16f, .3f)
    Canvas(Modifier.fillMaxSize()) {
        val room = Rect(18.dp.toPx(), (shape.top + if (story) 54.dp else 42.dp).toPx(), size.width - 18.dp.toPx(), size.height - (shape.bottom + 46.dp).toPx())
        // Two digits are not pulled as wide as six.
        val wide = minOf(room.width, room.height * .62f * workout.total.figure.length)
        val number = if (photo) null else type.line(workout.total.figure, Rect(room.center.x - wide / 2, room.top, room.center.x + wide / 2, room.bottom))
        glass(workout.exercises.map { it.sets }.filter { it.isNotEmpty() }, pane, built()) {
            if (number != null) drawPath(number, ground.figure) else with(ground) { photo() }
        }
    }
    if (photo) Canvas(Modifier.fillMaxSize()) { blend(PhotoShade, Rect(Offset.Zero, size), vertical = true) }
    Signature(workout.name, ground.ink, Modifier.padding(top = shape.top))
    val sets = workout.exercises.sumOf { it.sets.size }
    Foot(workout.total, "$sets sets", shape, ground, figure = photo)
}

private fun DrawScope.glass(exercises: List<List<PostedSet>>, pane: Pane, built: Float, behind: DrawScope.() -> Unit) {
    val shares = flutes(exercises.flatten())
    val starts = exercises.runningFold(0) { at, sets -> at + sets.size }.toSet()
    var x = 0f
    shares.forEachIndexed { at, share ->
        val width = size.width * share
        // A rib shows more than what is right behind it, squeezed to its own width. The glass slides in: at first it bends nothing.
        val most = minOf(width * pane.bend, width + pane.beside.dp.toPx(), size.width)
        val seen = width + (most - width) * built
        val from = (x + width / 2 - seen / 2).coerceIn(0f, size.width - seen)
        val squeeze = width / seen
        clipRect(x, 0f, x + width + .5f, size.height) {
            withTransform({ translate(x - from * squeeze, 0f); scale(squeeze, 1f, Offset.Zero) }) { behind() }
            // On a very wide rib the same shading would be a gradient.
            val depth = minOf(1f, 36.dp.toPx() / width) * built
            val rib = Rect(x, 0f, x + width, size.height)
            blend(listOf(0f to dark(pane.shadow * depth), .18f to dark(0f), .9f to dark(0f), 1f to dark(pane.shadow * .8f * depth)), rib)
            blend(listOf(.55f to Color.White.copy(alpha = 0f), .78f to Color.White.copy(alpha = pane.light * depth), .9f to Color.White.copy(alpha = 0f)), rib)
            if (at > 0 && at in starts) drawRect(Color.Black.copy(alpha = pane.seam * built), Offset(x, 0f), Size(1.2.dp.toPx(), size.height))
        }
        x += width
    }
}
