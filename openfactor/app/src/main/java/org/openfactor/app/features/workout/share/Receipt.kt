package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Paper = 292.dp
private const val TEETH = 32
/** With more exercises or sets than this the sets are too small to read, and only the names and their sums stay. */
private const val WITH_SETS = 10
private const val MOST_SETS = 40
private const val LINES = 24
private const val SHADOW = 28

private fun print(size: Float, weight: FontWeight = FontWeight.Medium) =
    TextStyle(fontFamily = AppFonts.mono, fontSize = size.sp, lineHeight = (size * 1.3f).sp, letterSpacing = (-.02f * size).sp, fontWeight = weight)

/** Everything that was done, printed: every set while it can be read, what each exercise comes to, and the workout itself as the barcode. Over a photo it lies in the corner. */
@Composable
internal fun ReceiptCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground, NoShade) {
    val photo = ground.photo != null
    val paper = AppPalette.MONO.colors(dark = false)
    val sets = workout.exercises.size <= WITH_SETS && workout.exercises.sumOf { it.sets.size } <= MOST_SETS
    val shown = if (workout.exercises.size <= LINES) workout.exercises else workout.exercises.take(LINES - 1)
    Column(Modifier.receiptSheet(shape, photo, built).drawBehind { receiptPaper(paper.background) }.padding(horizontal = 18.dp).padding(top = 22.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val ink = paper.content
        FitText(workout.name, PosterTitle.copy(fontSize = 42.sp), color = ink)
        val timed = workout.total.words.startsWith("minute")
        Text(workout.month.date() + if (workout.minutes > 0 && !timed) "  ${workout.minutes} min" else "", color = ink, style = print(11f))
        Perforation(ink)
        shown.forEach { exercise ->
            Row(Modifier.fillMaxWidth().padding(top = if (sets) 6.dp else 1.dp), Arrangement.spacedBy(10.dp)) {
                Text(exercise.name, Modifier.weight(1f), ink, style = print(12f, FontWeight.Bold), maxLines = if (sets) 2 else 1, overflow = TextOverflow.Ellipsis)
                Text(exercise.sum, color = ink, style = print(12f, FontWeight.Bold), maxLines = 1)
            }
            if (sets && exercise.sets.isNotEmpty()) Text(exercise.sets.joinToString("  ") { it.said }, Modifier.fillMaxWidth(), paper.muted, style = print(11f, FontWeight.Normal))
        }
        if (shown.size < workout.exercises.size) Text("and ${workout.exercises.size - shown.size} more", Modifier.fillMaxWidth(), ink, style = print(12f, FontWeight.Bold))
        Perforation(ink)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.SpaceBetween) {
            Text("Total", color = ink, style = print(21f, FontWeight.Bold))
            Text("${workout.total.figure} ${workout.total.words.removeSuffix(" lifted")}", color = ink, style = print(21f, FontWeight.Bold), maxLines = 1)
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(44.dp)) { barcode(workout.exercises, ink) }
        Text("Open Factor", Modifier.padding(top = 8.dp), color = ink, style = print(11f))
    }
}

/** Measure the entire roll without a height limit before fitting it to the picture, including the last line of type. */
internal fun Modifier.receiptSheet(shape: ShareShape, photo: Boolean, built: () -> Float) = layout { measurable, room_ ->
    val room = shape.height - shape.top - shape.bottom + if (photo) 0.dp else 16.dp
    val sheet = measurable.measure(Constraints.fixedWidth(Paper.roundToPx()))
    val scale = minOf(1.08f, room.toPx() * (if (photo) .66f else 1f) / sheet.height).coerceAtMost(if (photo) .74f else 1.08f)
    layout(room_.maxWidth, room_.maxHeight) {
        val x = if (photo) room_.maxWidth - 12.dp.toPx() - sheet.width * (1 + scale) / 2 else (room_.maxWidth - sheet.width) / 2f
        val middle = if (photo) shape.height.toPx() - shape.bottom.toPx() - sheet.height * scale / 2 else shape.top.toPx() - 8.dp.toPx() + room.toPx() / 2
        sheet.placeWithLayer(x.toInt(), (middle - sheet.height / 2f).toInt()) {
            scaleX = scale; scaleY = scale; rotationZ = if (photo) 3.5f else -2.2f
            // It comes out of the top edge, the way it is printed.
            translationY = -(1 - built()) * (middle + sheet.height * scale)
        }
    }
}

@Composable
internal fun Perforation(ink: Color) = Canvas(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp)) {
    drawLine(ink, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.4.dp.toPx(), 3.4.dp.toPx())))
}

/** White paper torn off at both ends, lying a little above what is under it. */
internal fun DrawScope.receiptPaper(colour: Color) {
    repeat(SHADOW) { at ->
        val out = (at - 2) * 1.2.dp.toPx()
        drawRoundRect(Color.Black.copy(alpha = .022f * (1 - at / SHADOW.toFloat())), Offset(-out, 9.dp.toPx() - out), Size(size.width + out * 2, size.height + out * 2), CornerRadius(maxOf(out, 0f) * 1.6f + 2.dp.toPx()))
    }
    val tooth = size.width / TEETH
    val deep = 5.dp.toPx()
    drawPath(Path().apply {
        moveTo(0f, 0f)
        repeat(TEETH) { lineTo((it + .5f) * tooth, -deep); lineTo((it + 1) * tooth, 0f) }
        lineTo(size.width, size.height)
        repeat(TEETH) { lineTo(size.width - (it + .5f) * tooth, size.height + deep); lineTo(size.width - (it + 1) * tooth, size.height) }
        close()
    }, colour)
}

/** A bar for every set, as wide as its reps, with more white after each exercise. */
private fun DrawScope.barcode(exercises: List<PostedExercise>, ink: Color) {
    val sets = exercises.flatMap { it.sets }
    val usual = sets.filter { it.all > 0 }.map { it.all }.ifEmpty { listOf(10) }.average().toFloat()
    fun PostedSet.bar() = (if (all > 0) all.toFloat() else usual) / usual
    val filled = exercises.filter { it.sets.isNotEmpty() }
    val gaps = sets.size * .5f + filled.size * .7f - 1.2f
    val bars = sets.sumOf { it.bar().toDouble() }.toFloat() + gaps
    val unit = (size.width / bars).coerceAtMost(22.dp.toPx())
    var x = (size.width - bars * unit) / 2
    filled.forEach { exercise ->
        exercise.sets.forEach { set -> drawRect(ink, Offset(x, 0f), Size(set.bar() * unit, size.height)); x += (set.bar() + .5f) * unit }
        x += .7f * unit
    }
}
