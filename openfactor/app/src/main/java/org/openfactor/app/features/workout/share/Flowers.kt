package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** An exercise as a flower: a ring for every set, the first one outside, and a petal for every rep. */
internal class Flower(val x: Float, val y: Float, val radius: Float, private val exercise: PostedExercise, private val turn: Float) {
    private class Ring(val petals: Path, val partials: Path)
    private val heart = radius * .15f
    private val rings = exercise.sets.mapIndexed { at, set ->
        val reach = radius * (1 - .72f * at / exercise.sets.size)
        val count = set.all
        val width = (if (count < 3) .42f else (sin(PI / count).toFloat() * .86f).coerceAtMost(.5f)) * reach
        // Between the petals of the ring outside it. A few petals go round like leaves on a stem instead, so none hides behind another.
        val shift = if (count < 5) at * GOLDEN else (at % 2) * PI / count
        Ring(Path(), Path()).also { ring ->
            repeat(count) { rep -> (if (rep < (set.reps ?: 0)) ring.petals else ring.partials).petal(shift + rep * 2 * PI / count, heart * .8f, reach, width) }
            // Timed or measured: there was nothing to count, so the ring is whole.
            if (count == 0) ring.petals.addOval(square(Offset(x, y), reach))
        }
    }

    private fun Path.petal(angle: Double, from: Float, to: Float, width: Float) {
        val along = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        fun at(out: Float, side: Float) = Offset(x + along.x * out - along.y * side, y + along.y * out + along.x * side)
        val foot = at(from, 0f)
        val tip = at(to, 0f)
        val low = from + (to - from) * .35f
        moveTo(foot.x, foot.y)
        listOf(-width, width).forEach { side ->
            val (first, second, end) = if (side < 0) Triple(at(low, side), at(to, side), tip) else Triple(at(to, side), at(low, side), foot)
            cubicTo(first.x, first.y, second.x, second.y, end.x, end.y)
        }
        close()
    }

    fun DrawScope.draw(colours: List<Color>, open: Float) {
        if (open <= 0f) return
        rotate(turn - 60f * (1 - open), Offset(x, y)) { scale(open, Offset(x, y)) {
            rings.forEachIndexed { at, ring ->
                val colour = colours[at % colours.size]
                drawPath(ring.petals, colour)
                drawPath(ring.partials, colour, alpha = .45f)
            }
            drawCircle(colours[rings.size % colours.size], heart, Offset(x, y))
        } }
    }

    private companion object { const val GOLDEN = 2.39996 }
}

/** How big a flower is, from 0 to 1: what was lifted in it. Without a weight there is nothing to compare, and it is as big as most. */
private fun List<PostedExercise>.sizes(): List<Float> {
    val most = mapNotNull { it.volumeKg }.maxOrNull() ?: 0.0
    return map { one -> one.volumeKg?.let { (it / most).toFloat() } ?: .4f }
}

/** As many round things as there are, side by side until none is on another. The same workout always grows the same way. */
internal fun packed(sizes: List<Float>, width: Float, height: Float): List<Pair<Offset, Float>> {
    val shares = sizes.map { sqrt(.25f + .75f * it) }
    val unit = sqrt(width * height * .64f / PI.toFloat() / shares.sumOf { (it * it).toDouble() }.toFloat())
    val radii = shares.map { (it * unit).coerceAtMost(minOf(width, height) * .48f) }
    val order = radii.indices.sortedByDescending { radii[it] }
    val x = FloatArray(radii.size)
    val y = FloatArray(radii.size)
    order.forEachIndexed { place, at ->
        val out = sqrt(place.toFloat() / radii.size)
        x[at] = width / 2 + cos(place * 2.4f) * width * .3f * out
        y[at] = height / 2 + sin(place * 2.4f) * height * .4f * out
    }
    repeat(ROUNDS) {
        for (a in radii.indices) {
            for (b in a + 1 until radii.size) {
                val apart = hypot(x[b] - x[a], y[b] - y[a]).coerceAtLeast(.01f)
                val both = radii[a] + radii[b]
                val over = both - apart
                if (over <= 0) continue
                val pushX = (x[b] - x[a]) / apart * over * .5f
                val pushY = (y[b] - y[a]) / apart * over * .5f
                x[a] -= pushX * radii[b] / both; y[a] -= pushY * radii[b] / both
                x[b] += pushX * radii[a] / both; y[b] += pushY * radii[a] / both
            }
            // A flower may grow over the edge, but its heart is always seen, and over the top there are words.
            x[a] = (x[a] + (width / 2 - x[a]) * .002f).coerceIn(radii[a] * .55f, width - radii[a] * .55f)
            y[a] = (y[a] + (height / 2 - y[a]) * .001f).coerceIn(radii[a], maxOf(radii[a], height - radii[a] * .55f))
        }
    }
    return radii.indices.map { Offset(x[it], y[it]) to radii[it] }
}

private const val ROUNDS = 700
private const val TURN = 47f

/** Black and paper carry every colour the app has. On a colour the flowers are cut from that colour and its ink. */
private fun ShareGround.flowerColours(): List<List<Color>> {
    if (!neutral) return listOf(listOf(deep, lerp(colour, Color.White, .78f), lerp(colour, deep, .42f)))
    fun of(palette: AppPalette) = palette.colors(dark = true)
    val (blue, yellow) = of(AppPalette.CHARCOAL).let { it.accent to it.food }
    val (orange, sand, pink) = of(AppPalette.EMBER).let { Triple(it.accent, it.complete, it.error) }
    val (green, lime) = of(AppPalette.MOSS).accent to of(AppPalette.EMBER).food
    val sky = of(AppPalette.MIDNIGHT).primary
    val ink = if (dark) Color.White else ink
    val deep = if (dark) colour else this.ink
    return listOf(listOf(blue, yellow, ink), listOf(orange, sand, deep), listOf(green, lime, yellow), listOf(ink, blue, yellow), listOf(pink, orange, ink), listOf(sky, blue, deep), listOf(yellow, orange, deep))
}

/** The workout in bloom. Over a photo it grows up from the bottom edge and leaves the photo to be seen. */
@Composable
internal fun FlowersCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground) {
    val story = shape == ShareShape.STORY
    val colours = remember(ground) { ground.flowerColours() }
    val stem = AppPalette.MOSS.colors(dark = true).accent
    val photo = ground.photo != null
    val width = ShareWidth.value * ShareDensity
    val top = (shape.top.value + if (story) 74 else 66) * ShareDensity
    val height = shape.height.value * ShareDensity
    val flowers = remember(workout.exercises, shape, photo) {
        // Without a set to draw there would be no petals, only a heart.
        val exercises = workout.exercises.filter { it.sets.isNotEmpty() }
        val sizes = exercises.sizes()
        val places = if (photo) garden(sizes, width, height, shape.bottom.value * ShareDensity) else packed(sizes, width, height - top).map { (at, radius) -> at + Offset(0f, top) to radius }
        places.mapIndexed { at, (place, radius) -> Flower(place.x, place.y, radius, exercises[at], at * TURN) }
    }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val now = built()
        if (photo) flowers.forEachIndexed { at, flower ->
            val grown = arrived(now, at, flowers.size)
            val stalk = Path().apply {
                moveTo(flower.x, size.height)
                quadraticTo(flower.x + (if (at % 2 == 0) -14 else 14) * density, (size.height + flower.y) / 2, flower.x, size.height + (flower.y - size.height) * grown)
            }
            drawPath(stalk, stem, style = Stroke(2.5.dp.toPx()))
        }
        flowers.forEachIndexed { at, flower -> with(flower) { draw(colours[at % colours.size], arrived(now, at, flowers.size)) } }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = Edge).padding(top = shape.top), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(end = 16.dp)) { FitText(workout.name, PosterTitle.copy(fontSize = 52.sp), color = ground.ink) }
        Column(horizontalAlignment = Alignment.End) {
            Text("${workout.reps} ${if (workout.reps == 1) "rep" else "reps"}", color = ground.ink, style = WordStyle, maxLines = 1)
            Text("Open Factor", color = ground.ink, style = WordStyle)
        }
    }
}

/** In the order they were done from left to right, and the more was lifted the higher they stand. */
private fun garden(sizes: List<Float>, width: Float, height: Float, bottom: Float): List<Pair<Offset, Float>> {
    val room = width / sizes.size
    return sizes.mapIndexed { at, size ->
        val radius = (room * .66f).coerceIn(17 * ShareDensity, 46 * ShareDensity) * (.72f + .5f * sqrt(size))
        val low = height - bottom - radius * .4f
        Offset((room * (at + .5f)).coerceIn(radius * .8f, width - radius * .8f), low - height * .27f * sqrt(size) - (at % 2) * radius * .7f) to radius
    }
}
