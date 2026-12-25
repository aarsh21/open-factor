package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** The two shapes people post: a story that fills a phone, and the tallest picture a feed shows whole. */
internal enum class ShareShape(val label: String, val height: Dp, /** Where an app draws its own controls over a story. */ val top: Dp, val bottom: Dp) {
    STORY("Story", 640.dp, 76.dp, 96.dp),
    POST("Post", 450.dp, 24.dp, 24.dp),
}

/** Every picture is laid out on this width at three pixels to a dp: 1080 pixels, on any phone and at any text size. */
internal val ShareWidth = 360.dp
internal const val ShareDensity = 3f

/** From the side of a picture to its words. */
internal val Edge = 20.dp

/** What a picture is drawn on: one flat colour, or a photo of their own. */
internal class ShareGround(
    val colour: Color, val ink: Color, /** The one thing that is drawn. */ val figure: Color, val palette: PaletteColors,
    val photo: ImageBitmap? = null, val place: () -> PhotoPlace = { PhotoPlace() },
    /** The flat colour around a photo that only fills a part of the picture. */ around: ShareGround? = null,
) {
    val plane: ShareGround = around ?: this
    val dark get() = colour.luminance() < .1f
    /** Black, or nearly white: a ground that any colour can stand on. */
    val neutral get() = dark || colour.luminance() > .8f

    /** The darkest of what is drawn on it, made of the ground's own colour. */
    val deep: Color get() = if (neutral) ink else palette.onPrimary

    /** What stands out from everything drawn in [figure]: a set that was a record. */
    val mark: Color get() = when {
        photo != null -> lerp(palette.accent, Color.White, .3f)
        dark -> Color.White
        neutral -> palette.accent
        ink.luminance() > .5f -> lerp(colour, Color.Black, .62f)
        else -> Color.White
    }

    /** Their photo in a frame of its own, filled whichever way it was pushed. */
    fun DrawScope.photo(width: Float = size.width, height: Float = size.height) {
        val at = place().within(photo ?: return, width, height)
        drawImage(photo, dstOffset = at.topLeft.round(), dstSize = IntSize(at.width.roundToInt() + 1, at.height.roundToInt() + 1), filterQuality = FilterQuality.High)
    }
}

/** The plane under a picture. A photo is darkened only where words stand on it. */
@Composable
internal fun Ground(ground: ShareGround, shade: Blend = PhotoShade, content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(ground.colour)) {
    if (ground.photo != null) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) { with(ground) { photo() } }
        Canvas(Modifier.fillMaxSize()) { blend(shade, Rect(Offset.Zero, size), vertical = true) }
    }
    content()
}

/** Colours one after another, each at its place from 0 to 1. */
internal typealias Blend = List<Pair<Float, Color>>

/**
 * [blend] across [area], from left to right or from the top down, two colours at a time.
 * One gradient through all of them looks the same, but one with more than three colours can bring down the software renderer that emulators draw with.
 */
internal fun DrawScope.blend(blend: Blend, area: Rect, vertical: Boolean = false) = blend.zipWithNext { (from, first), (to, second) ->
    if (first.alpha == 0f && second.alpha == 0f) return@zipWithNext
    // On whole pixels, so that two pieces never share one.
    fun edge(at: Float, start: Float, end: Float) = if (at <= 0f) start else if (at >= 1f) end else (start + (end - start) * at).roundToInt().toFloat()
    if (vertical) {
        val (top, bottom) = edge(from, area.top, area.bottom) to edge(to, area.top, area.bottom)
        if (bottom > top) drawRect(Brush.verticalGradient(listOf(first, second), top, bottom), Offset(area.left, top), Size(area.width, bottom - top))
    } else {
        val (left, right) = edge(from, area.left, area.right) to edge(to, area.left, area.right)
        if (right > left) drawRect(Brush.horizontalGradient(listOf(first, second), left, right), Offset(left, area.top), Size(right - left, area.height))
    }
}

internal fun dark(alpha: Float) = Color.Black.copy(alpha = alpha)

internal val PhotoShade: Blend = listOf(0f to dark(.5f), .28f to dark(0f), .5f to dark(0f), .8f to dark(.4f), 1f to dark(.6f))
/** For words from top to bottom. */
internal val FullShade: Blend = listOf(0f to dark(.5f), .3f to dark(.54f), 1f to dark(.66f))
/** For a picture that brings a paper of its own. */
internal val NoShade: Blend = emptyList()

internal val WordStyle = TextStyle(fontFamily = AppFonts.sans, fontSize = 16.sp, lineHeight = 21.sp, letterSpacing = (-.2).sp, fontWeight = FontWeight.SemiBold)

/** What it is and where it was logged, in one quiet line. */
@Composable
internal fun Signature(words: String, ink: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) = Row(modifier.fillMaxWidth().padding(horizontal = Edge),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = ink)
    Text(words, Modifier.weight(1f), color = ink, style = WordStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text("Open Factor", color = ink, style = WordStyle)
}

/** What it came to, at the foot of a picture, and one small fact across from it. */
@Composable
internal fun BoxScope.Foot(total: Headline, aside: String?, shape: ShareShape, ground: ShareGround, figure: Boolean = true) =
    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = Edge).padding(bottom = shape.bottom), Arrangement.spacedBy(6.dp)) {
        if (figure) Text(total.figure, Modifier.alignByBaseline(), ground.figure, style = bigFigure(36.sp).copy(fontWeight = FontWeight.Bold), maxLines = 1)
        Text(total.words, Modifier.alignByBaseline().weight(1f), ground.ink, style = WordStyle.copy(fontSize = 18.sp), maxLines = 1)
        if (aside != null) Text(aside, Modifier.alignByBaseline(), ground.ink, style = WordStyle.copy(fontSize = 18.sp), maxLines = 1)
    }

/** Missing when it is not known, or already what the total says. */
internal val PostedWorkout.time: String? get() = "$minutes min".takeIf { minutes > 0 && !total.words.startsWith("minute") }

/** How heavy it was beside the heaviest, from 0 to 1. Missing when nothing was lifted: that is not the same as light. */
internal fun PostedSet.share(heaviest: Double?): Float? = weightKg?.let { kg -> heaviest?.let { (kg / it).toFloat() } }

/** How much of [built] has reached the piece at [at] of [count]: each starts a little after the one before it, and all of them end together. */
internal fun arrived(built: Float, at: Int, count: Int): Float = ((built - .5f * at / count.coerceAtLeast(1)) / .5f).coerceIn(0f, 1f)

internal fun square(centre: Offset, radius: Float) = Rect(centre.x - radius, centre.y - radius, centre.x + radius, centre.y + radius)
