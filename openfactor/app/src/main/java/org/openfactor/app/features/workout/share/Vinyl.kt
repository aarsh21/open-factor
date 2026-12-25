package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Between two exercises, counted in grooves. */
private const val SILENCE = 5
private const val LABEL = .345f
/** How far the light spreads to one side, as a part of the way round. */
private const val SHINE = .07f

internal fun PostedMonth.date(): String = month.atDay(today).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))

/** The workout cut into a record, from the outside in: a groove for every rep, the heavier the brighter, and a silence between two exercises. Over a photo it is a picture disc. */
@Composable
internal fun VinylCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) {
    val story = shape == ShareShape.STORY
    val plane = ground.plane
    // The name stands on the label, and under a picture disc, which has none.
    val named = ground.photo != null && story
    val radius = if (named) 192.dp else if (story) 232.dp else 188.dp
    val x = if (named) 214.dp else if (story) 254.dp else 246.dp
    val y = if (named) 302.dp else if (story) 342.dp else 262.dp
    Box(Modifier.fillMaxSize().background(plane.colour)) {
        Canvas(Modifier.fillMaxSize()) { record(workout.exercises, ground, Offset(x.toPx(), y.toPx()), radius.toPx(), built()) }
        if (ground.photo == null) {
            val label = radius * LABEL
            val ink = if (plane.dark) plane.palette.onPrimary.takeIf { it != plane.figure } ?: plane.colour else plane.ink
            Column(Modifier.offset(x - label, y - label).size(label * 2).padding(horizontal = 16.dp, vertical = 20.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                FitText(workout.name, PosterTitle.copy(fontSize = 34.sp), Modifier.padding(top = 10.dp), ink)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val small = WordStyle.copy(fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 0.sp)
                    if (workout.minutes > 0) Text("${workout.minutes} min", color = ink, style = small)
                    Text(workout.month.date(), color = ink, style = small)
                }
            }
        } else if (named) FitText(workout.name, PosterTitle.copy(fontSize = 54.sp), Modifier.align(Alignment.BottomStart).padding(horizontal = Edge).padding(bottom = shape.bottom - 14.dp), plane.figure)
        val records = workout.records
        Signature(when (records) { 0 -> "${workout.total.figure} ${workout.total.words}"; 1 -> "Personal record"; else -> "$records personal records" }, plane.ink,
            Modifier.padding(top = shape.top - if (story) 6.dp else 0.dp), if (records > 0) Icons.Rounded.EmojiEvents else null)
    }
}

private fun DrawScope.record(exercises: List<PostedExercise>, ground: ShareGround, centre: Offset, radius: Float, built: Float) {
    val plane = ground.plane
    val photo = ground.photo != null
    val disc = Path().apply { addOval(square(centre, radius)) }
    if (photo) clipPath(disc) { translate(centre.x - radius, centre.y - radius) { with(ground) { photo(radius * 2, radius * 2) } } }
    else drawPath(disc, Vinyl)
    // A set without reps still played: it is as long as most.
    val sets = exercises.flatMap { it.sets }
    val usual = sets.filter { it.all > 0 }.map { it.all }.ifEmpty { listOf(10) }.average().toInt()
    val heaviest = sets.mapNotNull { it.weightKg }.maxOrNull()
    val outside = radius * .965f
    val inside = radius * if (photo) .13f else LABEL + .035f
    val grooves = sets.sumOf { if (it.all > 0) it.all else usual } + SILENCE * (exercises.size - 1)
    val step = (outside - inside) / grooves.coerceAtLeast(1)
    val line = Stroke((step * .5f).coerceAtMost(1.6.dp.toPx()))
    var at = outside
    exercises.forEachIndexed { track, exercise ->
        exercise.sets.forEach { set ->
            val loud = set.share(heaviest) ?: .4f
            repeat(if (set.all > 0) set.all else usual) { rep ->
                val whole = rep < (set.reps ?: usual)
                if (photo) drawCircle(Color.Black.copy(alpha = .10f + .10f * loud), at, centre, style = line)
                else drawCircle(Color.White.copy(alpha = (.07f + .15f * loud) * if (whole) 1f else .45f), at, centre, style = line)
                at -= step
            }
        }
        if (photo && track < exercises.lastIndex) drawCircle(Color.White.copy(alpha = .22f), at - step * SILENCE / 2, centre, style = Stroke(1.dp.toPx()))
        at -= step * SILENCE
    }
    // Light falls on it from both sides, and settles once it has stopped turning.
    val light = if (photo) .24f else .34f
    val shine = Brush.sweepGradient(0f to Color.White.copy(alpha = light), SHINE to Color.White.copy(alpha = 0f), 1f to Color.White.copy(alpha = light), center = centre)
    listOf(0f, 180f).forEach { side ->
        rotate(side + 168f - 140f * (1 - built), centre) {
            // Brightest in the middle: the same wedge, once to each side. Light adds up, so there is no line where they meet.
            listOf(1f, -1f).forEach { way -> scale(1f, way, centre) { drawArc(shine, 0f, 360f * SHINE, true, centre - Offset(radius, radius), Size(radius * 2, radius * 2), blendMode = BlendMode.Plus) } }
        }
    }
    if (!photo) drawCircle(if (plane.dark) plane.figure else plane.colour, radius * LABEL, centre)
    drawCircle(plane.colour, radius * .026f, centre)
}

/** A record is black whatever it lies on, and a touch lighter than a black page. */
private val Vinyl = AppPalette.MIDNIGHT.colors(dark = true).settingsBackground
