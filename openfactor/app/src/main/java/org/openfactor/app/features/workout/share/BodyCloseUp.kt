package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One side of the body as shapes that can take any colour. */
internal class BodyShapes(svg: String) {
    val size: Size = Box.find(svg)!!.destructured.let { (width, height) -> Size(width.toFloat(), height.toFloat()) }
    val outline = mutableListOf<Path>()
    val muscles = mutableListOf<Pair<String, Path>>()

    init {
        Shape.findAll(svg).forEach { found ->
            val name = Name.find(found.value)?.groupValues?.get(1) ?: return@forEach
            val path = PathParser().parsePathString(Drawing.find(found.value)?.groupValues?.get(1) ?: return@forEach).toPath()
            when (name) { "body" -> outline += path; "bone" -> Unit; else -> muscles += name to path }
        }
    }

    private companion object {
        val Box = Regex("viewBox=\"0 0 ([\\d.]+) ([\\d.]+)\"")
        val Shape = Regex("<path\\b[^>]*>")
        val Name = Regex("\\bid=\"([^\"]+)\"")
        val Drawing = Regex("\\bd=\"([^\"]+)\"")
    }
}

/** Which part of a body of [size] fills a frame: everything in [seen], as close as it can be without losing the shape of a body around it. */
internal fun closeUp(size: Size, seen: Rect, frame: Size): Rect {
    val widest = size.width * .94f
    val scale = minOf(frame.width / (seen.width * 1.08f), frame.height / (seen.height * 1.12f)).coerceIn(minOf(frame.height * .97f / size.height, frame.width / widest), frame.width / size.width * 1.62f)
    val room = Size(frame.width / scale, frame.height / scale)
    fun start(middle: Float, room: Float, all: Float) = if (room >= all) (all - room) / 2 else (middle - room / 2).coerceIn(0f, all - room)
    return Rect(Offset(start(size.width / 2, room.width, size.width), start(seen.center.y, room.height, size.height)), room)
}

/** Where the work went, seen close: the side that did most of it, and only as much of the body as was trained. */
@Composable
internal fun CloseUpCard(name: String, muscles: Map<String, Double>, shape: ShareShape, ground: ShareGround) = Ground(ground) {
    val context = LocalContext.current
    val sides by produceState(MuscleDrawings.shapes, context) {
        value = withContext(Dispatchers.IO) { MuscleDrawings.loadShapes(context) }
    }
    val worked = remember(muscles) { muscles.mapKeys { it.key.replace(" ", "").lowercase() } }
    val side = remember(sides, worked) { sides.maxByOrNull { one -> one.muscles.map { it.first }.distinct().sumOf { worked[it.lowercase()] ?: 0.0 } } }
    val photo = ground.photo != null
    // Over a photo of a body another one only gets in the way, so there it is small, whole and cut out of paper.
    val place = if (photo) Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = shape.bottom).size(shape.height * .27f, shape.height * .56f)
        else Modifier.fillMaxSize().padding(top = shape.top + 34.dp).clipToBounds()
    if (side != null) Canvas(place) {
        val seen = side.muscles.filter { it.first.lowercase() in worked }.map { it.second.getBounds() }.reduceOrNull { all, one -> Rect(minOf(all.left, one.left), minOf(all.top, one.top), maxOf(all.right, one.right), maxOf(all.bottom, one.bottom)) }
            ?: Rect(Offset.Zero, side.size)
        val view = closeUp(side.size, if (photo) Rect(Offset.Zero, side.size) else seen, size)
        val scale = size.width / view.width
        val body = when { photo -> ground.ink; ground.dark -> ground.palette.elevated; else -> ground.ink }
        // The harder it worked, the further it stands from the body: light on a dark one, deep on a pale one. Little work is the same colour closer by, never a grey.
        val pale = body.luminance() > .5f
        val strong = when { ground.neutral || photo -> ground.palette.accent; pale -> ground.colour; else -> lerp(ground.colour, Color.White, .82f) }
        val weak = if (ground.neutral || photo || pale) lerp(body, strong, .32f) else lerp(body, ground.colour, .62f)
        val rest = if (ground.dark && !photo) lerp(body, Color.White, .1f) else lerp(body, ground.colour, if (pale && !photo) .08f else .16f)
        val most = worked.values.max()
        withTransform({ scale(scale, scale, Offset.Zero); translate(-view.left, -view.top) }) {
            side.outline.forEach { drawPath(it, body) }
            side.muscles.forEach { (muscle, path) -> drawPath(path, worked[muscle.lowercase()]?.let { lerp(weak, strong, (it / most).toFloat()) } ?: rest) }
        }
    }
    Signature(name, ground.ink, Modifier.padding(top = shape.top))
}
