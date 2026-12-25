package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sqrt

/** How far the stack is looked down on: the height of a plate's round top beside its width. */
private const val TILT = .27f

/**
 * The workout as plates on one bar, the first set at the bottom. The face of a plate is its weight, as on a real one, its thickness the reps, partials paler on top,
 * and bare bar parts two exercises. A set without a weight had no plate. Over a photo they are steel, and the photo is mirrored in them.
 */
@Composable
internal fun PlatesCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground) {
    val story = shape == ShareShape.STORY
    val photo = ground.photo != null
    Canvas(Modifier.fillMaxSize()) {
        val foot = size.height - (shape.bottom + if (story) 74.dp else 64.dp).toPx()
        val exercises = workout.exercises.map { one -> one.sets.filter { it.weightKg != null } }.filter { it.isNotEmpty() }
        if (photo) stack(exercises, Offset(size.width - 92.dp.toPx(), foot), (if (story) 250.dp else 190.dp).toPx(), 74.dp.toPx(), ground, built())
        else stack(exercises, Offset(size.width / 2, foot), foot - (shape.top + if (story) 48.dp else 34.dp).toPx(), (if (story) 142.dp else 118.dp).toPx(), ground, built())
    }
    Signature(workout.name, ground.ink, Modifier.padding(top = shape.top))
    Row(Modifier.align(if (photo) Alignment.BottomEnd else Alignment.BottomCenter).padding(horizontal = Edge).padding(bottom = shape.bottom), Arrangement.spacedBy(8.dp)) {
        FitText(workout.total.figure, bigFigure(if (story) 46.sp else 38.sp).copy(fontWeight = FontWeight.Bold), Modifier.alignByBaseline(), ground.figure)
        Text(workout.total.words, Modifier.alignByBaseline(), ground.ink, style = WordStyle.copy(fontSize = 19.sp), maxLines = 1)
    }
}

/** What a plate is made of: the metal itself, where the light falls on it, and where it does not. */
private class Metal(val base: Color, val light: Color, val deep: Color) {
    val top = lerp(base, light, .62f)
    val seam = lerp(deep, Color.Black, .35f)
    val round: Blend = listOf(0f to deep, .16f to light, .42f to base, .88f to deep, 1f to lerp(deep, light, .6f))
    fun mixed(other: Color, share: Float) = Metal(lerp(base, other, share), lerp(light, other, share), lerp(deep, other, share))
}

private fun metals(ground: ShareGround): Pair<Metal, Metal> {
    val photo = ground.photo != null
    val coloured = photo || ground.dark
    val base = if (photo) lerp(Color.White, Color.Black, .08f) else if (coloured) ground.figure else lerp(ground.ink, ground.colour, .08f)
    val plain = Metal(base, if (coloured) lerp(base, Color.White, .6f) else lerp(ground.ink, ground.colour, .62f), lerp(base, Color.Black, if (coloured) .5f else .3f))
    val mark = if (photo) ground.palette.accent else ground.mark
    return plain to Metal(mark, lerp(mark, Color.White, if (photo) .6f else .8f), lerp(mark, Color.Black, .32f))
}

private fun DrawScope.stack(exercises: List<List<PostedSet>>, foot: Offset, height: Float, widest: Float, ground: ShareGround, built: Float) {
    val sets = exercises.flatten()
    val heaviest = sets.mapNotNull { it.weightKg }.maxOrNull() ?: return
    val between = if (exercises.size < 2) 0f else minOf(7.dp.toPx(), height * .22f / (exercises.size - 1))
    // A set whose reps nobody counted is as thick as most.
    val counted = sets.map { it.all }.filter { it > 0 }
    val usual = if (counted.isEmpty()) 8 else (counted.average().toInt()).coerceAtLeast(1)
    val rep = minOf((height - between * (exercises.size - 1) - widest * TILT * 2) / sets.sumOf { if (it.all > 0) it.all else usual }, 12.dp.toPx())
    val (plain, marked) = metals(ground)
    val bar = plain.mixed(if (ground.photo == null) ground.colour else plain.deep, .45f)
    val thin = maxOf(3.5.dp.toPx(), widest * .045f)
    fun wide(set: PostedSet) = widest * maxOf(.12f, sqrt(set.share(heaviest) ?: 1f))
    var y = foot.y - wide(sets.first()) * TILT
    var at = 0
    exercises.forEachIndexed { index, all ->
        val there = arrived(built, at, sets.size)
        if (index > 0 && there > 0f) disc(foot.x, y, y - between, thin, bar, null)
        if (index > 0) y -= between
        all.forEach { set ->
            // Each is let down onto the one below it.
            val landed = arrived(built, at++, sets.size)
            val fall = (1 - landed) * 70.dp.toPx()
            val metal = if (set.record) marked else plain
            val whole = (if (set.all > 0) set.reps ?: 0 else usual) * rep
            val partial = set.partials * rep
            if (landed > 0f) {
                disc(foot.x, y - fall, y - whole - fall, wide(set), metal, ground)
                if (partial > 0f) disc(foot.x, y - whole - fall, y - whole - partial - fall, wide(set), metal.mixed(if (ground.photo == null) ground.colour else metal.deep, if (ground.photo == null) .5f else .2f), ground)
            }
            y -= whole + partial
        }
    }
    if (built >= 1f) disc(foot.x, y, y - minOf(14.dp.toPx(), widest * .14f), thin, bar, null)
}

/** A round plate from [from] up to [to]. With a photo behind it the rim is polished: it shows a narrow band of the photo, the other way round. */
private fun DrawScope.disc(x: Float, from: Float, to: Float, radius: Float, metal: Metal, mirror: ShareGround?) {
    val flat = radius * TILT
    fun oval(y: Float) = Rect(x - radius, y - flat, x + radius, y + flat)
    fun rim(below: Float) = Path().apply {
        moveTo(x - radius, to)
        lineTo(x - radius, from + below)
        arcTo(oval(from + below), 180f, -180f, false)
        lineTo(x + radius, to)
        close()
    }
    val rim = rim(0f)
    // The line between two plates: what is left of a darker one a hair lower.
    drawPath(rim(.7.dp.toPx()), metal.seam)
    val photo = mirror?.photo
    val around = Rect(x - radius, to - flat, x + radius, from + flat)
    clipPath(rim) {
        blend(metal.round, around)
        if (photo == null) return@clipPath
        val band = IntSize(photo.width, (photo.height * .12f).toInt().coerceAtLeast(1))
        val start = (photo.height * (to / size.height) * .85f).toInt().coerceIn(0, photo.height - band.height)
        scale(-1f, 1f, Offset(x, to)) {
            drawImage(photo, IntOffset(0, start), band, IntOffset((x - radius).toInt(), (to - flat).toInt()), IntSize((radius * 2).toInt() + 1, (from - to + flat * 2).toInt() + 1), alpha = .72f)
        }
        blend(Polish, around)
    }
    drawOval(Brush.linearGradient(0f to metal.top, .42f to lerp(metal.top, metal.light, .8f), 1f to metal.top, start = Offset(x - radius, to - flat), end = Offset(x + radius, to + flat)), oval(to).topLeft, oval(to).size)
}

private val Polish: Blend = listOf(0f to dark(.55f), .16f to Color.White.copy(alpha = .55f), .4f to Color.White.copy(alpha = 0f), .4f to dark(0f), .8f to dark(.5f), 1f to Color.White.copy(alpha = .35f))
