package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun ShareFoodPage(day: NutritionDay, onClose: () -> Unit) {
    val posted = remember(day) { day.posted() } ?: return
    FullPage(onClose) {
        // Losing a style in a sync must never put a named receipt in place of a picture of totals.
        key(posted.styles) {
            ShareGallery("Share day", "food", posted.styles, posted, { it.label }, posted::spoken, food = true, onClose = onClose) { style, shape, ground, built ->
                FoodPictureOf(style, posted, shape, ground, built)
            }
        }
    }
}

@Composable
internal fun FoodPictureOf(style: FoodStyle, day: PostedDay, shape: ShareShape, ground: ShareGround, built: () -> Float) {
    if (style == FoodStyle.RECEIPT) {
        FoodReceipt(day, shape, ground)
        return
    }
    Ground(ground, FullShade) {
        Column(Modifier.fillMaxSize().padding(top = shape.top, bottom = shape.bottom)) {
            Signature(day.date, ground.ink)
            when (style) {
                FoodStyle.CITRUS -> {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp), Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) { citrus(day.foods, ground, built()) }
                        Column(Modifier.width(142.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            FitText(day.kcal, bigFigure(62.sp).copy(fontWeight = FontWeight.Bold), color = ground.figure, smallest = .15f)
                            Text("kcal", color = ground.ink, style = WordStyle)
                            day.estimate?.let { FitText(it, WordStyle.copy(fontSize = 11.sp, lineHeight = 15.sp), Modifier.widthIn(max = 124.dp), ground.ink) }
                        }
                    }
                    MacroRow(day, ground)
                }
                FoodStyle.TIFFIN -> {
                    Tiffin(day.meals, ground, Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp))
                    EnergyLine(day, ground)
                }
                FoodStyle.RIBBONS -> {
                    EnergyLine(day, ground)
                    Ribbons(day.macros, ground, Modifier.weight(1f).fillMaxWidth())
                }
                FoodStyle.RECEIPT -> Unit
            }
        }
    }
}

@Composable
private fun EnergyLine(day: PostedDay, ground: ShareGround) =
    Row(Modifier.fillMaxWidth().padding(horizontal = Edge), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        FitText(day.kcal, bigFigure(88.sp).copy(fontWeight = FontWeight.Bold), Modifier.weight(1f, fill = false).alignByBaseline(), ground.figure, smallest = .15f)
        Column(Modifier.alignBy(LastBaseline)) {
            day.estimate?.let { FitText(it, WordStyle.copy(fontSize = 12.sp, lineHeight = 16.sp), Modifier.widthIn(max = 132.dp), ground.ink) }
            Text("kcal", color = ground.ink, style = WordStyle.copy(fontSize = 24.sp, lineHeight = 28.sp))
        }
    }

@Composable
private fun MacroRow(day: PostedDay, ground: ShareGround) {
    if (day.macros.none { it.grams != null }) return
    Row(Modifier.fillMaxWidth().padding(horizontal = Edge), Arrangement.spacedBy(8.dp)) {
        day.macros.forEach { macro ->
            Column(Modifier.weight(1f)) {
                FitText(macro.amount, bigFigure(24.sp), color = ground.figure, smallest = .28f)
                Text(macro.name, color = ground.ink, style = WordStyle.copy(fontSize = 14.sp))
            }
        }
    }
}

/** A cut fruit. A food takes its share of the circle, with a little white pith between neighbours.
 * On a day of zero-calorie drinks only, every entry gets the same space. */
private fun DrawScope.citrus(foods: List<PostedFood>, ground: ShareGround, built: Float) {
    val radius = size.minDimension * .489f
    val inside = 86.dp.toPx()
    val rim = radius - 10.dp.toPx()
    val ink = ground.figure
    val energy = foods.sumOf { it.kcal }
    // More slices than can be told apart are pressed together in order.
    val slices = foods.chunked((foods.size + 47) / 48)
    val pulp = Path()
    fun point(degrees: Float, r: Float): Offset {
        val radians = degrees * PI / 180
        return center + Offset(cos(radians).toFloat(), sin(radians).toFloat()) * r
    }
    scale(.965f + .035f * built, .965f + .035f * built, center) {
        drawCircle(ink, radius - 2.dp.toPx(), style = Stroke(4.dp.toPx()))
        drawCircle(ink, radius - 6.dp.toPx(), style = Stroke(.8.dp.toPx()))
        var angle = -106f
        slices.forEachIndexed { at, slice ->
            val fraction = if (energy > 0) slice.sumOf { it.kcal } / energy else slice.size.toDouble() / foods.size
            val sweep = (360 * fraction).toFloat()
            val start = angle
            angle += sweep
            if (sweep < .2f) return@forEachIndexed
            val gap = minOf(1.6f, sweep * .16f)
            val end = angle - gap
            val fill = if (ground.photo == null) lerp(ground.colour, ink, .6f + .39f * ((at * 7 + 2) % 5) / 4) else ink.copy(alpha = .8f)
            val reach = rim - (1f - arrived(built, at, slices.size)) * 8.dp.toPx()
            pulp.reset()
            pulp.arcTo(square(center, reach), start + gap, sweep - gap * 2, true)
            pulp.arcTo(square(center, inside), end, gap * 2 - sweep, false)
            pulp.close()
            drawPath(pulp, fill)
            // Fine tapered cells grow outwards, at a slight slant, ending just inside the rind.
            val cells = (sweep / 3).toInt()
            repeat(cells) { cell ->
                val a = start + gap + (sweep - 2 * gap) * (cell + .5f) / cells
                val length = .42f + .5f * ((cell * 13 + at * 7) % 19) / 18f
                val outer = reach - 3.dp.toPx()
                val inner = outer - (reach - inside - 6.dp.toPx()) * length
                val cut = if (ground.photo == null) ground.colour else Color.Black
                drawLine(cut.copy(alpha = .55f), point(a, inner), point(a + .5f, outer), 1.25.dp.toPx(), StrokeCap.Round)
            }
            if (sweep > 15f) rotate(start + sweep / 2, center) {
                val seed = center + Offset(inside + 10.dp.toPx(), 0f)
                drawOval(ground.colour, seed - Offset(6.dp.toPx(), 2.dp.toPx()), Size(12.dp.toPx(), 4.dp.toPx()))
            }
        }
    }
}
