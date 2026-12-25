package org.openfactor.app

import android.content.Context
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The app's own digits as shapes, so that a line of them can be pulled to any width and height. */
internal class StretchedType(context: Context) {
    private val paint = Paint().apply { typeface = context.resources.getFont(R.font.geist_sans); fontVariationSettings = "'wght' 800"; textSize = 300f; letterSpacing = -.05f }

    /** [text] from the first to the last drop of ink inside [frame]. */
    fun line(text: String, frame: Rect): Path {
        val shape = android.graphics.Path()
        paint.getTextPath(text, 0, text.length, 0f, 0f, shape)
        val ink = RectF().also { shape.computeBounds(it, true) }
        shape.transform(Matrix().apply { setRectToRect(ink, RectF(frame.left, frame.top, frame.right, frame.bottom), Matrix.ScaleToFit.FILL) })
        return shape.asComposePath()
    }
}

/** How tall every line is, the first the tallest. As steep as it can be while the last can still be seen. */
internal fun taper(lines: Int, height: Float, least: Float): List<Float> {
    var step = .70f
    fun heights() = generateSequence(1f) { it * step }.take(lines).toList().let { all -> all.map { it / all.sum() * height } }
    while (step < 1f && heights().last() < least) step += .01f
    return heights()
}

/**
 * One lift. The weights that led to it stand under it like the ground it was built on; without a way up it is there once for every rep, or as often as can be told apart.
 * Over a photo the number itself is the window the photo is seen through.
 */
@Composable
internal fun LayersCard(name: String, best: BestLift, shape: ShareShape, ground: ShareGround, built: () -> Float) {
    val story = shape == ShareShape.STORY
    val plane = ground.plane
    val type = LocalContext.current.let { remember(it) { StretchedType(it) } }
    Box(Modifier.fillMaxSize().background(plane.colour)) {
        Column(Modifier.fillMaxSize().padding(top = shape.top)) {
            Signature(if (best.record) "Personal record" else name, plane.ink, icon = if (best.record) Icons.Rounded.EmojiEvents else null)
            Row(Modifier.fillMaxWidth().padding(horizontal = Edge).padding(top = if (story) 10.dp else 4.dp), Arrangement.spacedBy(16.dp)) {
                val size = ((if (story) 28 else 24) * when (best.exercise.length) { in 0..26 -> 1f; in 27..42 -> .82f; else -> .68f }).sp
                Text(best.exercise, Modifier.weight(1f).alignByBaseline(), plane.ink, style = PosterTitle.copy(fontSize = size, letterSpacing = (-.025).em, lineHeight = 1.06.em), maxLines = if (best.exercise.length > 26) 3 else 2, overflow = TextOverflow.Ellipsis)
                Text(best.headline.words, Modifier.alignByBaseline(), plane.ink, style = bigFigure(if (story) 28.sp else 24.sp).copy(letterSpacing = (-.04).em), maxLines = 1)
            }
            val below = if (ground.photo != null) shape.bottom else 0.dp
            Canvas(Modifier.weight(1f).fillMaxWidth().padding(top = if (story) 16.dp else 12.dp, bottom = below)) {
                if (ground.photo != null) window(best.headline.figure, type, ground, story, shape, below.toPx(), built())
                else strata(best.steps.ifEmpty { List(best.reps.coerceIn(1, (size.height / 6.dp.toPx()).toInt().coerceAtLeast(1))) { best.headline.figure } }, type, plane, built())
            }
        }
    }
}

private fun DrawScope.strata(lines: List<String>, type: StretchedType, plane: ShareGround, built: Float) {
    var top = 0f
    val side = 12.dp.toPx()
    taper(lines.size, size.height, 5.dp.toPx()).forEachIndexed { at, height ->
        val line = Rect(side, top, size.width - side, top + height - maxOf(1.5.dp.toPx(), height * .07f))
        scale(1f, arrived(built, at, lines.size), Offset(0f, top)) { drawPath(type.line(lines[at], line), plane.figure) }
        top += height
    }
}

/** On a tall picture a digit to a line, while that can still be read as one number. Otherwise all of them beside each other, as tall as it is. */
private fun DrawScope.window(figure: String, type: StretchedType, ground: ShareGround, story: Boolean, shape: ShareShape, below: Float, built: Float) {
    val side = 14.dp.toPx()
    val lines = if (story && figure.length <= 3 && figure.all { it.isDigit() }) figure.map { "$it" } else listOf(figure)
    val height = size.height / lines.size
    val above = shape.height.toPx() - below - size.height
    lines.forEachIndexed { at, line ->
        val frame = Rect(Offset(side, at * height), Size(size.width - side * 2, height - if (at < lines.lastIndex) 8.dp.toPx() else 0f))
        scale(1f, arrived(built, at, lines.size), frame.topLeft) {
            // The whole photo stands still behind the page, and every digit shows its own part of it.
            clipPath(type.line(line, frame)) { translate(0f, -above) { with(ground) { photo(size.width, shape.height.toPx()) } } }
        }
    }
}
