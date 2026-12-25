package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One line of a poster: how tall its letters are, and whether the name goes on under it. */
internal class PosterLine(val text: String, val size: Float, val ends: Boolean)

/** Fewer names than this are no line-up. */
internal const val LINE_UP = 3
private val Headliners = listOf(50f, 40f, 31f)
private const val LEADING = 1.02f
private const val AFTER = .3f
/** Where letters stand in their line, and the size they are laid out at before they get their own. */
private const val BASELINE = .8f
private const val DRAWN = 40f
private const val BETWEEN = "  •  "

/**
 * The way a festival prints its bands: the first names large on lines of their own, the others smaller and beside each other.
 * [wide] is how wide a text is at a size of one. As large as [height] allows.
 */
internal fun lineUp(names: List<String>, width: Float, height: Float, wide: (String) -> Float): List<PosterLine> {
    fun at(scale: Float, shown: List<String>): List<PosterLine> {
        var last = Float.MAX_VALUE
        val lines = mutableListOf<PosterLine>()
        shown.take(Headliners.size).forEachIndexed { at, name ->
            val most = minOf(Headliners[at] * scale, last)
            val whole = minOf(most, width / wide(name))
            val words = name.split(' ')
            // A long name is worth more on two lines than small on one.
            val halves = (1 until words.size).map { words.take(it).joinToString(" ") to words.drop(it).joinToString(" ") }.minByOrNull { maxOf(wide(it.first), wide(it.second)) }
            if (whole < most * .72f && halves != null) {
                last = minOf(most, width / maxOf(wide(halves.first), wide(halves.second)))
                lines += PosterLine(halves.first, last, false)
                lines += PosterLine(halves.second, last, true)
            } else { last = whole; lines += PosterLine(name, whole, true) }
        }
        val others = shown.drop(Headliners.size)
        // The others share one size, small enough for the longest of them.
        val size = minOf(21f * scale, last * .8f, others.minOfOrNull { width / wide(it) } ?: last)
        var line = ""
        var long = 0f
        val between = wide(BETWEEN)
        others.forEach { name ->
            val its = wide(name)
            if (line.isNotEmpty() && (long + between + its) * size > width) { lines += PosterLine(line, size, true); line = name; long = its }
            else if (line.isEmpty()) { line = name; long = its }
            else { line += BETWEEN + name; long += between + its }
        }
        if (line.isNotEmpty()) lines += PosterLine(line, size, true)
        return lines
    }
    fun List<PosterLine>.height() = sumOf { (it.size * LEADING + if (it.ends) it.size * AFTER else 0f).toDouble() }
    var shown = names
    while (true) {
        var scale = 1.2f
        while (scale > .5f) { at(scale, shown).let { if (it.height() <= height) return it }; scale -= .04f }
        // Smaller than this cannot be read: the last ones are only counted.
        val left = shown.count { !it.startsWith("and ") } - 1
        if (left <= Headliners.size) return at(.5f, shown)
        shown = names.take(left) + "and ${names.size - left} more"
    }
}

/** Every exercise as a name on the bill. What was lifted most plays last and stands on top. */
@Composable
internal fun LineUpCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround) = Ground(ground, FullShade) {
    val story = shape == ShareShape.STORY
    val measurer = rememberTextMeasurer()
    val type = PosterTitle.copy(letterSpacing = PosterTitle.letterSpacing / 2)
    Column(Modifier.fillMaxSize().padding(top = shape.top, bottom = shape.bottom), horizontalAlignment = Alignment.CenterHorizontally) {
        Signature(workout.month.date(), ground.ink)
        FitText(workout.name, PosterTitle.copy(fontSize = if (story) 118.sp else 84.sp), Modifier.padding(horizontal = 14.dp).padding(top = if (story) 6.dp else 0.dp), ground.figure, .2f)
        val names = remember(workout.exercises) { workout.exercises.withIndex().sortedByDescending { it.value.volumeKg ?: 0.0 }.map { it.value.name } }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (story) 16.dp else 8.dp, bottom = 10.dp)) {
            val room = DpSize(maxWidth, maxHeight)
            // Found once: it takes hundreds of tries, and each asks how wide the same names are.
            val bill = remember(names, room, measurer) {
                val widths = HashMap<String, Float>()
                lineUp(names, room.width.value, room.height.value) { text -> widths.getOrPut(text) { measurer.wide(text, type) } }.map { it to measurer.at(it.text, type) }
            }
            Canvas(Modifier.fillMaxSize()) { bill(bill, ground.ink) }
        }
        val time = if (workout.minutes > 0 && !workout.total.words.startsWith("minute")) " in ${workout.minutes} min" else ""
        Text("${workout.total.figure} ${workout.total.words}$time", color = ground.ink, style = WordStyle, maxLines = 1)
    }
}

private fun DrawScope.bill(lines: List<Pair<PosterLine, TextLayoutResult>>, ink: Color) {
    val used = lines.sumOf { (line, _) -> (line.size * LEADING + if (line.ends) line.size * AFTER else 0f).toDouble() }.toFloat() * density
    val names = lines.count { it.first.ends }
    // What is left over goes between the names, never into one hole at the end.
    val spare = ((size.height - used) / names).coerceAtMost(16.dp.toPx())
    var top = (size.height - used - spare * names).coerceAtLeast(0f) / 2
    lines.forEach { (line, text) ->
        val scale = line.size / DRAWN
        val foot = top + line.size * density * BASELINE
        withTransform({ translate((size.width - text.size.width * scale) / 2, foot - text.firstBaseline * scale); scale(scale, scale, Offset.Zero) }) { drawText(text, ink) }
        top += line.size * density * (LEADING + if (line.ends) AFTER else 0f) + if (line.ends) spare else 0f
    }
}

/** Always laid out at one size and then drawn at another, so finding the size lays nothing out twice. */
private fun TextMeasurer.at(text: String, type: androidx.compose.ui.text.TextStyle): TextLayoutResult = measure(text, type.copy(fontSize = DRAWN.sp), maxLines = 1, softWrap = false)
private fun TextMeasurer.wide(text: String, type: androidx.compose.ui.text.TextStyle): Float = at(text, type).size.width / (DRAWN * ShareDensity)
