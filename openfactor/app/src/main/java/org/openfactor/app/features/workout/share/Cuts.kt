package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.sqrt

/** Where [count] cuts stand in a field: how many to a row, how far apart, and how long the longest can be. */
internal class CutRows(val perRow: Int, val rows: Int, val apart: Float, val longest: Float)

internal fun cutRows(count: Int, width: Float, height: Float): CutRows {
    val rows = (1..9).firstOrNull { width / ceil(count / it.toFloat()) >= 26f || height / it < 70f } ?: 9
    val perRow = ceil(count / rows.toFloat()).toInt()
    val apart = minOf(width / perRow, 46f)
    return CutRows(perRow, rows, apart, minOf(height / rows * .9f, apart * 16f))
}

private class Cut(val x: Float, val middle: Float, val length: Float, val open: Float, val bow: Float) {
    /** Two curves between the tips, [wider] and moved [aside] for the shadow under it and the light on its lip. */
    fun path(wider: Float = 0f, times: Float = 1f, aside: Float = 0f) = Path().apply {
        val top = middle - length / 2
        val open = open * times + wider
        val x = x + aside
        moveTo(x + bow * .2f, top)
        cubicTo(x - open * 1.1f + bow, top + length * .3f, x - open * .9f + bow, top + length * .72f, x - bow * .2f, top + length)
        cubicTo(x + open * .9f + bow, top + length * .72f, x + open * 1.1f + bow, top + length * .3f, x + bow * .2f, top)
        close()
    }
}

/** The plane itself, cut open once for every exercise: as long as its reps, as wide open as its heaviest set. Without a weight the cut stays shut. Their photo is what is seen through them. */
@Composable
internal fun CutsCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) {
    val story = shape == ShareShape.STORY
    val plane = ground.plane
    val measurer = rememberTextMeasurer(cacheSize = 24)
    Box(Modifier.fillMaxSize().background(plane.colour)) {
        Canvas(Modifier.fillMaxSize()) {
            val field = Rect(24.dp.toPx(), (shape.top + if (story) 46.dp else 38.dp).toPx(), size.width - 24.dp.toPx(), size.height - (shape.bottom + if (story) 66.dp else 54.dp).toPx())
            cuts(workout.exercises, field, ground, measurer, built())
        }
        Signature(workout.name, plane.ink, Modifier.padding(top = shape.top))
        Foot(workout.total, workout.time, shape, plane)
    }
}

private fun DrawScope.cuts(exercises: List<PostedExercise>, field: Rect, ground: ShareGround, measurer: TextMeasurer, built: Float) {
    val plane = ground.plane
    val heaviest = exercises.mapNotNull { it.heaviestKg }.maxOrNull() ?: return
    val reps = exercises.map { one -> one.sets.sumOf { it.all } }
    val most = reps.max().coerceAtLeast(1)
    val rows = cutRows(exercises.size, field.width / density, field.height / density)
    // What each was done with stands under it, while there is a row to stand under.
    val said = rows.rows == 1
    val tall = (field.height - if (said) 22.dp.toPx() else 0f) / rows.rows
    val longest = minOf(rows.longest.dp.toPx(), tall)
    val apart = rows.apart.dp.toPx()
    val cuts = exercises.mapIndexed { at, one ->
        val row = at / rows.perRow
        val inRow = minOf(rows.perRow, exercises.size - row * rows.perRow)
        val length = longest * if (reps[at] > 0) .34f + .66f * reps[at] / most else .55f
        val open = one.heaviestKg?.let { minOf(apart * .4f, longest * .1f) * sqrt((it / heaviest).toFloat()) * arrived(built, at, exercises.size) } ?: 0f
        Cut(field.center.x + (at % rows.perRow + .5f - inRow / 2f) * apart, field.top + (row + .5f) * tall, length, maxOf(.6.dp.toPx(), open), minOf(5.dp.toPx(), length * .02f))
    }
    val shade = lerp(plane.colour, Color.Black, if (plane.dark) .6f else .3f)
    val lip = lerp(plane.colour, Color.White, if (plane.dark) .3f else .5f)
    val inside = if (plane.dark) plane.figure else lerp(plane.colour, Color.Black, .86f)
    cuts.forEachIndexed { at, cut ->
        // A soft shadow out of hard ones: blurring is not there on every phone.
        repeat(SOFT) { step -> drawPath(cut.path((step * .9f - 1f).dp.toPx(), 1.5f, cut.open * .5f + 1.2.dp.toPx()), shade.copy(alpha = .2f)) }
        drawPath(cut.path(1.1.dp.toPx(), aside = (-.9f).dp.toPx()), lip)
        val marked = exercises[at].record && ground.photo == null
        clipPath(cut.path()) {
            if (ground.photo != null) with(ground) { photo() } else drawRect(if (marked) plane.mark else inside, Offset(cut.x - apart, cut.middle - cut.length / 2), Size(apart * 2, cut.length))
            drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = if (marked) .35f else .7f), .55f to Color.Transparent, startX = cut.x - cut.open, endX = cut.x + cut.open),
                Offset(cut.x - cut.open * 1.5f, cut.middle - cut.length / 2), Size(cut.open * 3, cut.length))
        }
        if (said) exercises[at].heaviest?.let { weight ->
            val words = measurer.measure(weight, PosterTitle.copy(fontSize = minOf(17f, rows.apart * .38f).sp, letterSpacing = 0.sp), maxLines = 1)
            drawText(words, plane.ink, Offset(cut.x - words.size.width / 2f, field.bottom - words.size.height))
        }
    }
}

private const val SOFT = 5
