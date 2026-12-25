package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sqrt

/** Two streets seen from above at the angle every drawn city has. */
private const val ACROSS = .866f
private const val DOWN = .5f
private val SKY = 14.dp
private const val UNCOUNTED = .45f

/** Everything that was lifted, as the city it built: a street for every exercise, a tower for every set, a floor for every rep. The heavier the set, the wider it stands. */
@Composable
internal fun CityCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground) {
    val story = shape == ShareShape.STORY
    val photo = ground.photo != null
    // Over a photo the city stands in the lower half.
    val foot = shape.height - shape.bottom - if (story) 112.dp else 92.dp
    val tallest = if (photo) shape.height * .2f else shape.height * if (story) .40f else .34f
    Canvas(Modifier.fillMaxSize().clipToBounds()) { city(workout.exercises.map { it.sets }.filter { it.isNotEmpty() }, ground, foot.toPx(), tallest.toPx(), if (photo) .8f else 1f, built()) }
    Column(Modifier.align(Alignment.BottomStart).padding(bottom = shape.bottom)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
            FitText(workout.total.figure, bigFigure(80.sp).copy(fontWeight = FontWeight.Bold), Modifier.weight(1f, fill = false).alignByBaseline(), ground.figure)
            Text(workout.total.words, Modifier.alignByBaseline(), color = ground.ink, style = bigFigure(24.sp).copy(letterSpacing = (-.8).sp), maxLines = 1)
        }
        Signature(workout.name, ground.ink, Modifier.padding(top = 4.dp))
    }
}

private class Faces(val top: Color, val left: Color, val right: Color) {
    fun faint(ground: Color) = Faces(lerp(top, ground, .4f), lerp(left, ground, .55f), lerp(right, ground, .55f))
}

private fun ShareGround.faces(): Faces = when {
    photo != null || dark -> palette.accent.let { Faces(lerp(it, Color.White, .58f), it, lerp(it, Color.Black, .58f)) }
    neutral -> Faces(lerp(ink, colour, .84f), lerp(ink, colour, .26f), ink)
    else -> Faces(lerp(colour, Color.White, .66f), lerp(colour, deep, .52f), deep)
}

/** How tall the tallest tower may be, when the one furthest back has [sky] above it and every step nearer adds [step]. What nobody counted is nearly half as tall. */
internal fun cityHeight(streets: List<List<Int>>, sky: Float, step: Float): Float {
    val most = streets.maxOf { it.max() }
    return streets.flatMapIndexed { y, sets -> sets.mapIndexed { x, reps -> (sky + (x + y) * step) / if (reps == 0) UNCOUNTED else reps / most.toFloat() } }.min()
}

private fun DrawScope.city(streets: List<List<PostedSet>>, ground: ShareGround, foot: Float, tallest: Float, share: Float, built: Float) {
    if (streets.isEmpty()) return
    val sets = streets.flatten()
    val heaviest = sets.mapNotNull { it.weightKg }.maxOrNull()
    val most = sets.maxOf { it.all }.takeIf { it > 0 }
    val long = streets.maxOf { it.size }
    // The ground never takes so much that nothing is left to build in.
    val block = minOf((size.width * share + 60.dp.toPx()) / ((long + streets.size) * ACROSS), 84.dp.toPx(), foot * .55f / ((long + streets.size) * DOWN))
    val middle = size.width / 2 - (long - streets.size) * block * ACROSS / 2
    val back = foot - (long + streets.size) * block * DOWN
    // No roof is cut off, however far back it stands.
    val height = cityHeight(streets.map { sets -> sets.map { it.all } }, back - SKY.toPx(), block * DOWN).coerceAtMost(tallest)
    val floor = if (most == null) 0f else (height / most).coerceAtMost(block * .5f)
    fun at(x: Float, y: Float, up: Float) = Offset(middle + (x - y) * block * ACROSS, back + (x + y) * block * DOWN - up)
    val whole = ground.faces()
    val faint = whole.faint(ground.colour)
    // From the back to the front, so what stands nearer covers what stands behind it.
    val towers = streets.flatMapIndexed { y, street -> street.mapIndexed { x, set -> Triple(x, y, set) } }.sortedBy { it.first + it.second }
    towers.forEachIndexed { place, (x, y, set) ->
        val wide = set.share(heaviest)?.let { .5f + .42f * sqrt(it) } ?: .6f
        val side = (1 - wide) / 2
        val risen = arrived(built, place, towers.size)
        fun storey(from: Float, to: Float, faces: Faces) {
            val (near, far) = x + 1 - side to y + 1 - side
            face(faces.left, at(x + side, far, from), at(near, far, from), at(near, far, to), at(x + side, far, to))
            face(faces.right, at(near, far, from), at(near, y + side, from), at(near, y + side, to), at(near, far, to))
            face(faces.top, at(x + side, y + side, to), at(near, y + side, to), at(near, far, to), at(x + side, far, to))
        }
        // Timed or measured: one solid block, as high as half the tallest.
        if (set.all == 0) storey(0f, maxOf(height * UNCOUNTED * risen, 1f), whole)
        else repeat((set.all * risen).toInt()) { rep ->
            val gap = (floor * .15f).coerceIn(1f, 2.2.dp.toPx())
            storey(rep * floor, (rep + 1) * floor - gap, if (rep < (set.reps ?: 0)) whole else faint)
        }
    }
}

private fun DrawScope.face(colour: Color, a: Offset, b: Offset, c: Offset, d: Offset) = drawPath(Path().apply {
    moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y)
    close()
}, colour)
