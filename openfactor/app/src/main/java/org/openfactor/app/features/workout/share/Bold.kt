package org.openfactor.app

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Smaller than this, in dp, a block of names cannot be read on a phone. */
private const val READABLE = 11.5f
private const val TALLEST = 96f
private const val SPACE = .24f

/** Words one after another at a size of one: where each of them starts, and how many lines they take when [size] of them have to fit into [width]. */
internal fun flowed(widths: List<Float>, size: Float, width: Float): List<Offset> {
    var x = 0f
    var line = 0
    return widths.map { wide ->
        if (x > 0f && x + wide * size > width) { x = 0f; line++ }
        Offset(x, line * size).also { x += (wide + SPACE) * size }
    }
}

/** The largest size at which all of them fit, and never wider than the longest word allows. */
internal fun flowSize(widths: List<Float>, width: Float, height: Float): Float {
    var low = 4f
    var high = minOf(TALLEST, width / widths.max())
    repeat(14) {
        val middle = (low + high) / 2
        if (flowed(widths, middle, width).last().y + middle <= height) low = middle else high = middle
    }
    return low
}

private class BoldWord(val text: String, val paint: Paint, val mark: Boolean) { val wide = paint.measureText(text) / paint.textSize }

private class BoldType(context: Context) {
    private val sans = context.resources.getFont(R.font.geist_sans)
    private val serif = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = context.resources.getFont(R.font.geist_serif_regular); textSize = 100f; letterSpacing = -.03f }
    private val weights = HashMap<Int, Paint>()

    private fun sans(weight: Int) = weights.getOrPut(weight) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans; textSize = 100f; letterSpacing = -.035f; fontVariationSettings = "'wght' $weight" }
    }

    /** Every name as bold as it was heavy, and after it how heavy that was. What had no weight is as thin as type gets and has no number. Only a number that is the record itself has its colour. */
    fun words(exercises: List<PostedExercise>, rest: Int): List<BoldWord> {
        val heaviest = exercises.mapNotNull { it.heaviestKg }.maxOrNull() ?: 1.0
        return exercises.flatMap { one ->
            val paint = sans(100 + (80 * (one.heaviestKg ?: 0.0) / heaviest).roundToInt() * 10)
            one.name.split(' ').filter { it.isNotEmpty() }.map { BoldWord(it, paint, false) } + listOfNotNull(one.heaviest?.let { BoldWord(it, serif, one.sets.any { set -> set.record && set.weightKg == one.heaviestKg }) })
        } + if (rest > 0) "and $rest more".split(' ').map { BoldWord(it, serif, false) } else emptyList()
    }
}

/** The whole workout as one block of type. */
@Composable
internal fun BoldCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround) = Ground(ground, FullShade) {
    val type = LocalContext.current.let { remember(it) { BoldType(it) } }
    val story = shape == ShareShape.STORY
    val width = ShareWidth.value - 36
    val height = (shape.height - shape.top - shape.bottom).value - 21 - 8 - 34
    val (words, size) = remember(workout.exercises, shape) {
        val all = workout.exercises
        fun fitted(shown: Int) = type.words(all.take(shown), all.size - shown).let { it to flowSize(it.map(BoldWord::wide), width, height) }
        // The last ones are only counted where all of them would be too small to read.
        generateSequence(all.size) { it - 1 }.takeWhile { it > 0 }.map(::fitted).firstOrNull { it.second >= READABLE } ?: fitted(1)
    }
    Column(Modifier.fillMaxSize().padding(top = shape.top, bottom = shape.bottom)) {
        Signature(workout.name, ground.ink)
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = if (story) 8.dp else 6.dp)) {
            val canvas = drawContext.canvas.nativeCanvas
            val marked = if (ground.neutral || ground.photo != null) ground.palette.accent.takeIf { ground.photo == null } ?: ground.mark else ground.mark
            flowed(words.map { it.wide }, size, width).forEachIndexed { at, place ->
                val word = words[at]
                word.paint.textSize = size * density
                word.paint.color = (if (word.mark) marked else ground.ink).toArgb()
                canvas.drawText(word.text, place.x * density, (place.y + size * .82f) * density, word.paint)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge), Arrangement.SpaceBetween) {
            Text("${workout.total.figure} ${workout.total.words}", color = ground.ink, style = WordStyle, maxLines = 1)
            workout.time?.let { Text(it, color = ground.ink, style = WordStyle, maxLines = 1) }
        }
    }
}
