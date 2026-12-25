package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Between two exercises, counted in the space between two sets. */
private const val ExerciseGap = 4f
private const val PartialInk = .42f

/**
 * The workout itself as the picture: a column for every set, a brick for every rep, partials lighter on top.
 * [built] lays them from the ground up, the first set first, and is read only while drawing.
 */
@Composable
internal fun RepBricks(columns: List<List<RepColumn>>, ink: Color, modifier: Modifier = Modifier, built: () -> Float = { 1f }) {
    val tallest = columns.maxOfOrNull { sets -> sets.maxOfOrNull { it.height } ?: 0 }?.coerceAtLeast(1) ?: return
    val count = columns.sumOf { it.size }
    Canvas(modifier) {
        val between = 2.dp.toPx().coerceAtMost(size.width / (count * 5f))
        val gaps = (count - columns.size) * between + (columns.size - 1) * between * ExerciseGap
        val width = (size.width - gaps) / count
        val row = size.height / tallest
        val mortar = (row * .16f).coerceIn(.5.dp.toPx(), 2.dp.toPx())
        val progress = built()
        var x = 0f
        var at = 0
        fun brick(level: Float, height: Float, alpha: Float) {
            drawRect(ink.copy(alpha = ink.alpha * alpha), Offset(x, size.height - level * row - height), Size(width, height))
        }
        columns.forEach { sets ->
            sets.forEach { set ->
                // Every column starts a little after the one before it, and all of them end together with [built].
                val start = .5f * at / count
                val share = ((progress - start) / .5f).coerceIn(0f, 1f)
                val reps = set.reps
                if (reps == null) brick(0f, size.height * share, 1f) // Timed or measured: one solid piece of work.
                else repeat((set.height * share).toInt()) { level -> brick(level.toFloat(), row - mortar, if (level < reps) 1f else PartialInk) }
                x += width + between
                at++
            }
            x += between * (ExerciseGap - 1)
        }
    }
}
