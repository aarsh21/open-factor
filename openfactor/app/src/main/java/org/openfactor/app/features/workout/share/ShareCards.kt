package org.openfactor.app

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/** The two shapes people post: a story that fills a phone, and the tallest picture a feed shows whole. */
internal enum class ShareShape(val label: String, val height: Dp, /** Where an app draws its own controls over a story. */ val top: Dp, val bottom: Dp) {
    STORY("Story", 640.dp, 76.dp, 96.dp),
    POST("Post", 450.dp, 24.dp, 24.dp),
}

/** Every picture is laid out on this width at three pixels to a dp: 1080 pixels, on any phone and at any text size. */
internal val ShareWidth = 360.dp
internal const val ShareDensity = 3f

private val Edge = 24.dp

/** One lift, as big as it fits, over the climb that led to it, or over its own reps while there is none yet. */
@Composable
internal fun BestLiftCard(name: String, best: BestLift, shape: ShareShape, built: () -> Float) {
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().background(OF.accent)) {
        Signature(if (best.record) "Personal record" else name, shape, ink, if (best.record) Icons.Rounded.EmojiEvents else null)
        Spacer(Modifier.height(if (shape == ShareShape.STORY) 64.dp else 34.dp))
        BigHeadline(best.headline, ink)
        val title = PosterTitle.copy(fontSize = 34.sp, lineHeight = 37.sp)
        val place = Modifier.padding(horizontal = Edge).padding(top = if (shape == ShareShape.STORY) 14.dp else 6.dp)
        if (shape == ShareShape.STORY) Text(best.exercise, place, color = ink, style = title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else FitText(best.exercise, title, place, ink)
        val picture = Modifier.padding(top = if (shape == ShareShape.STORY) 32.dp else 16.dp).weight(1f).fillMaxWidth()
        if (best.climb.isClimb()) Climb(best.climb, ink, picture, built) else RepBricks(listOf(best.sets), ink, picture, built)
    }
}

/** Everything that was lifted, standing on every rep it took. */
@Composable
internal fun TotalCard(workout: PostedWorkout, shape: ShareShape, built: () -> Float) {
    val ink = MaterialTheme.colorScheme.onPrimary
    Column(Modifier.fillMaxSize().background(OF.accent)) {
        Signature(workout.name, shape, ink)
        Spacer(Modifier.height(if (shape == ShareShape.STORY) 64.dp else 34.dp))
        BigHeadline(workout.total, ink)
        RepBricks(workout.columns, ink, Modifier.padding(top = 28.dp).weight(1f).fillMaxWidth(), built)
    }
}

/** Where the work went. The figures are dark artwork, so the page behind them stays dark in every theme. */
@Composable
internal fun MusclesCard(name: String, muscles: Map<String, Double>, shape: ShareShape) {
    Column(Modifier.fillMaxSize().background(OF.palette.navigation)) {
        Signature(name, shape, Color.White)
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).padding(top = 16.dp, bottom = shape.bottom), Arrangement.Center) {
            listOf(false, true).forEach { back -> TrainingMuscleMap(muscles, Modifier.weight(1f).fillMaxHeight(), back) }
        }
    }
}

/** Their own picture and one number. */
@Composable
internal fun PhotoCard(name: String, headline: Headline, photo: Uri, shape: ShareShape, onLoaded: (Boolean) -> Unit) {
    Box(Modifier.fillMaxSize().background(OF.palette.navigation)) {
        AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { onLoaded(true) }, onError = { onLoaded(false) })
        Column(Modifier.fillMaxSize().background(PhotoShade)) {
            Signature(name, shape, Color.White)
            Spacer(Modifier.weight(1f))
            BigHeadline(headline, Color.White, Modifier.padding(bottom = shape.bottom), size = 112)
        }
    }
}

private val PhotoShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .62f), .3f to Color.Transparent, .5f to Color.Transparent, .8f to Color.Black.copy(alpha = .66f), 1f to Color.Black.copy(alpha = .8f))
private val WordStyle = TextStyle(fontFamily = AppFonts.sans, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Signature(name: String, shape: ShareShape, ink: Color, icon: ImageVector? = null) = Row(Modifier.fillMaxWidth().padding(horizontal = Edge).padding(top = shape.top),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
    Text(name, Modifier.weight(1f), color = ink, style = WordStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text("Open Factor", color = ink, style = WordStyle)
}

/** The figure runs from edge to edge, whatever it is, unless [size] is smaller; its words sit right under it. */
@Composable
private fun BigHeadline(headline: Headline, ink: Color, modifier: Modifier = Modifier, size: Int = 184) = Column(modifier.fillMaxWidth().padding(horizontal = Edge)) {
    BasicText(headline.figure, Modifier.asTallAsDigits().fitWidth(.3f), bigFigure(size.sp).copy(color = ink, fontWeight = FontWeight.Bold), maxLines = 1, softWrap = false)
    Text(headline.words, Modifier.padding(top = (size / 9).dp), color = ink, style = bigFigure(if (size > 150) 40.sp else 30.sp).copy(letterSpacing = (-1).sp), maxLines = 1)
}

/** A line of text keeps room above and below for letters no number has. At this size that room is a hole in the picture. */
private fun Modifier.asTallAsDigits() = layout { measurable, constraints ->
    val line = measurable.measure(constraints)
    val height = (line[FirstBaseline] * DIGIT_SHARE).toInt()
    layout(line.width, height) { line.place(0, height - line[FirstBaseline]) }
}

/** How much of the way from the top of the line to its foot a digit takes up, in the app's typeface. */
private const val DIGIT_SHARE = .71f
