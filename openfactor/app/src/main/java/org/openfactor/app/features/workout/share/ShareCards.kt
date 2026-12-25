package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle as TypeStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The two shapes people post: a story that fills a phone, and the tallest picture a feed shows whole. */
internal enum class ShareShape(val label: String, val height: Dp, /** Where an app draws its own controls over a story. */ val top: Dp, val bottom: Dp) {
    STORY("Story", 640.dp, 76.dp, 96.dp),
    POST("Post", 450.dp, 24.dp, 24.dp),
}

/** Every picture is laid out on this width at three pixels to a dp: 1080 pixels, on any phone and at any text size. */
internal val ShareWidth = 360.dp
internal const val ShareDensity = 3f

private val Edge = 24.dp

/** What a picture is drawn on: one flat colour, or a photo of their own. */
internal class ShareGround(val colour: Color, val ink: Color, /** The one number. */ val figure: Color, val palette: PaletteColors, val photo: ImageBitmap? = null, val place: () -> PhotoPlace = { PhotoPlace() })

/** The plane under every picture. A photo is darkened only where words stand on it. */
@Composable
private fun Ground(ground: ShareGround, shade: Brush = PhotoShade, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().background(ground.colour)) {
    if (ground.photo != null) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val at = ground.place().within(ground.photo, size.width, size.height)
            drawImage(ground.photo, dstOffset = at.topLeft.round(), dstSize = IntSize(at.width.roundToInt() + 1, at.height.roundToInt() + 1), filterQuality = FilterQuality.High)
        }
        Box(Modifier.fillMaxSize().background(shade))
    }
    Column(Modifier.fillMaxSize(), content = content)
}

/** One lift, as big as it fits, over the climb that led to it, or over its own reps while there is none yet. */
@Composable
internal fun BestLiftCard(name: String, best: BestLift, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground) {
    val story = shape == ShareShape.STORY
    Signature(if (best.record) "Personal record" else name, shape, ground.ink, if (best.record) Icons.Rounded.EmojiEvents else null)
    if (ground.photo != null) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(if (story) 64.dp else 34.dp))
    BigHeadline(best.headline, ground, size = if (ground.photo != null) 132 else 184)
    val title = PosterTitle.copy(fontSize = 34.sp, lineHeight = 37.sp)
    val place = Modifier.padding(horizontal = Edge).padding(top = if (story) 14.dp else 6.dp)
    if (story) Text(best.exercise, place, color = ground.ink, style = title, maxLines = 2, overflow = TextOverflow.Ellipsis)
    else FitText(best.exercise, title, place, ground.ink)
    if (ground.photo != null) { Spacer(Modifier.height(shape.bottom)); return@Ground }
    val picture = Modifier.padding(top = if (story) 32.dp else 16.dp).weight(1f).fillMaxWidth()
    if (best.climb.isClimb()) Climb(best.climb, ground.figure, picture, built) else RepBricks(listOf(best.sets), ground.figure, picture, built)
}

/** Everything that was lifted, standing on every rep it took. */
@Composable
internal fun TotalCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground) {
    Signature(workout.name, shape, ground.ink)
    if (ground.photo != null) {
        Spacer(Modifier.weight(1f))
        BigHeadline(workout.total, ground, Modifier.padding(bottom = shape.bottom), size = 132)
    } else {
        Spacer(Modifier.height(if (shape == ShareShape.STORY) 64.dp else 34.dp))
        BigHeadline(workout.total, ground)
        RepBricks(workout.columns, ground.figure, Modifier.padding(top = 28.dp).weight(1f).fillMaxWidth(), built)
    }
}

/** Where the work went. */
@Composable
internal fun MusclesCard(name: String, muscles: Map<String, Double>, shape: ShareShape, ground: ShareGround) = Ground(ground, ListShade) {
    Signature(name, shape, ground.ink)
    CompositionLocalProvider(LocalPalette provides ground.palette) {
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).padding(top = 16.dp, bottom = shape.bottom), Arrangement.Center) {
            listOf(false, true).forEach { back -> TrainingMuscleMap(muscles, Modifier.weight(1f).fillMaxHeight(), back) }
        }
    }
}

/** The whole workout as a set list: every exercise on a line of its own, as large as their number allows. */
@Composable
internal fun ExercisesCard(workout: PostedWorkout, shape: ShareShape, ground: ShareGround) = Ground(ground, ListShade) {
    val story = shape == ShareShape.STORY
    Signature(workout.month.month.atDay(workout.month.today).format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)), shape, ground.ink)
    val long = workout.exercises.size > 9
    FitText(workout.name, PosterTitle.copy(fontSize = (if (story) 72 else 60).minus(if (long) 16 else 0).sp), Modifier.padding(horizontal = Edge).padding(top = if (!story) 14.dp else if (long) 22.dp else 40.dp), ground.figure)
    BoxWithConstraints(Modifier.padding(horizontal = Edge).padding(top = if (!story) 10.dp else if (long) 14.dp else 28.dp).weight(1f).fillMaxWidth()) {
        val lines = (maxHeight / LeastLine).toInt()
        val shown = if (workout.exercises.size <= lines) workout.exercises else workout.exercises.take(lines - 1)
        val rest = workout.exercises.size - shown.size
        val line = (maxHeight / (shown.size + if (rest > 0) 1 else 0)).coerceAtMost(46.dp)
        val full = WordStyle.copy(fontSize = (line.value * .43f).coerceIn(11.5f, 20f).sp, lineHeight = 1.12.em)
        val wraps = line >= 30.dp
        val measurer = rememberTextMeasurer()
        // One size for the whole list: lines of different sizes look like a mistake. A long name takes a second line, or where there is no room for one, sets that size.
        val style = remember(shown, full, maxWidth) {
            if (wraps) return@remember full
            fun wide(text: String, bold: Boolean) = measurer.measure(text, if (bold) full.copy(fontWeight = FontWeight.Bold) else full, maxLines = 1).size.width / ShareDensity
            val fit = shown.minOf { (maxWidth.value - Between.value) / (wide(it.name, false) + wide(it.best, true) + if (it.record) line.value * .4f + 6 else 0f) }
            full.copy(fontSize = full.fontSize * fit.coerceIn(.72f, 1f))
        }
        Column {
            shown.forEach { exercise ->
                Row(Modifier.fillMaxWidth().height(line), Arrangement.spacedBy(Between), Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        Text(exercise.name, Modifier.weight(1f, fill = false).wrapContentHeight(unbounded = true), color = ground.ink, style = style, maxLines = if (wraps) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (exercise.record) Icon(Icons.Rounded.EmojiEvents, null, Modifier.size((line.value * .4f).coerceAtMost(18f).dp), tint = ground.figure)
                    }
                    Text(exercise.best, color = ground.figure, style = style.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), maxLines = 1)
                }
            }
            if (rest > 0) Box(Modifier.height(line), Alignment.CenterStart) { Text("and $rest more", color = ground.ink, style = style) }
        }
    }
    val time = if (workout.minutes > 0 && !workout.total.words.startsWith("minute")) " · ${workout.minutes} min" else ""
    Text("${workout.total.figure} ${workout.total.words}$time", Modifier.padding(horizontal = Edge).padding(top = 14.dp, bottom = shape.bottom), color = ground.ink, style = WordStyle, maxLines = 1)
}

/** Lines closer than this cannot be read on a phone. */
private val LeastLine = 15.5.dp
private val Between = 14.dp

/** Every day of the month as a brick, and the ones that were trained laid. */
@Composable
internal fun MonthCard(month: PostedMonth, shape: ShareShape, ground: ShareGround, built: () -> Float) = Ground(ground, ListShade) {
    val story = shape == ShareShape.STORY
    Signature(month.month.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH), shape, ground.ink)
    if (ground.photo != null) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(if (story) 48.dp else 30.dp))
    BigHeadline(Headline("${month.workouts}", "workouts"), ground, size = if (ground.photo != null || !story) 132 else 184)
    MonthBricks(month, ground.figure, (if (ground.photo != null) Modifier.height(if (story) 190.dp else 130.dp) else Modifier.weight(1f))
        .fillMaxWidth().padding(horizontal = Edge).padding(top = if (story) 32.dp else 20.dp), built)
    Spacer(Modifier.height(shape.bottom))
}

private val PhotoShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .42f), .25f to Color.Transparent, .4f to Color.Transparent, .72f to Color.Black.copy(alpha = .42f), 1f to Color.Black.copy(alpha = .66f))
/** For words from top to bottom. */
private val ListShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .42f), .3f to Color.Black.copy(alpha = .46f), 1f to Color.Black.copy(alpha = .62f))
private val WordStyle = TypeStyle(fontFamily = AppFonts.sans, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Signature(name: String, shape: ShareShape, ink: Color, icon: ImageVector? = null) = Row(Modifier.fillMaxWidth().padding(horizontal = Edge).padding(top = shape.top),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
    Text(name, Modifier.weight(1f), color = ink, style = WordStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text("Open Factor", color = ink, style = WordStyle)
}

/** The figure runs from edge to edge, whatever it is, unless [size] is smaller; its words sit right under it. */
@Composable
private fun BigHeadline(headline: Headline, ground: ShareGround, modifier: Modifier = Modifier, size: Int = 184) = Column(modifier.fillMaxWidth().padding(horizontal = Edge)) {
    BasicText(headline.figure, Modifier.asTallAsDigits().fitWidth(.3f), bigFigure(size.sp).copy(color = ground.figure, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
    Text(headline.words, Modifier.padding(top = (size / 9).dp), color = ground.ink, style = bigFigure(if (size > 150) 40.sp else 32.sp).copy(letterSpacing = (-1).sp), maxLines = 1)
}

/** A line of text keeps room above and below for letters no number has. At this size that room is a hole in the picture. */
private fun Modifier.asTallAsDigits() = layout { measurable, constraints ->
    val line = measurable.measure(constraints)
    val height = (line[FirstBaseline] * DIGIT_SHARE).toInt()
    layout(line.width, height) { line.place(0, height - line[FirstBaseline]) }
}

/** How much of the way from the top of the line to its foot a digit takes up, in the app's typeface. */
private const val DIGIT_SHARE = .71f
