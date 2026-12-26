package org.openfactor.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/** A stack of tins, as deep as the meal in each. A little room in every tin for the printing on the front. */
@Composable
internal fun Tiffin(meals: List<PostedMeal>, ground: ShareGround, modifier: Modifier) {
    val metal = ground.figure
    val ink = if (metal.luminance() > .4f) Color.Black else Color.White
    val total = meals.sumOf { it.kcal }
    Box(modifier, Alignment.Center) {
        Column(Modifier.width(258.dp).height((124 + 58 * meals.size).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.fillMaxWidth().height(46.dp)) {
                val grip = Rect(center.x - 43.dp.toPx(), 4.dp.toPx(), center.x + 43.dp.toPx(), size.height)
                drawRoundRect(metal, grip.topLeft, grip.size, CornerRadius(15.dp.toPx()), Stroke(7.dp.toPx()))
                drawRoundRect(metal, Offset(9.dp.toPx(), size.height - 19.dp.toPx()), Size(size.width - 18.dp.toPx(), 19.dp.toPx()), CornerRadius(11.dp.toPx()))
                drawRoundRect(metal, Offset(0f, size.height - 10.dp.toPx()), Size(size.width, 10.dp.toPx()), CornerRadius(5.dp.toPx()))
                drawLine(ink.copy(alpha = .4f), Offset(9.dp.toPx(), size.height - 10.dp.toPx()), Offset(size.width - 9.dp.toPx(), size.height - 10.dp.toPx()), 1.dp.toPx())
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val extra = (maxHeight - 46.dp * meals.size).coerceAtLeast(0.dp)
                Column {
                    meals.forEach { meal ->
                        val fraction = if (total > 0) (meal.kcal / total).toFloat() else 1f / meals.size
                        Row(Modifier.width(250.dp).height(46.dp + extra * fraction).padding(top = 2.dp)
                            .drawBehind { tin(metal, ink) }.padding(horizontal = 26.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Text(meal.name, color = ink, style = WordStyle)
                            Box(Modifier.weight(1f), Alignment.CenterEnd) {
                                FitText(meal.kcal.wholeNumber(), bigFigure(27.sp), color = ink)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.tin(metal: Color, ink: Color) {
    val bounds = Rect(Offset.Zero, size)
    val rim = CornerRadius(4.dp.toPx())
    val foot = CornerRadius(16.dp.toPx())
    val tin = Path().apply { addRoundRect(RoundRect(bounds, rim, rim, foot, foot)) }
    val light = lerp(metal, ink, .44f)
    clipPath(tin) {
        blend(listOf(0f to metal, .028f to light, .07f to metal, .16f to lerp(metal, ink, .1f), .67f to metal, .88f to lerp(metal, ink, .12f), .96f to light, 1f to metal), bounds)
        drawRect(ink.copy(alpha = .2f), size = Size(size.width, 3.dp.toPx()))
        drawRect(ink.copy(alpha = .2f), Offset(0f, size.height - 5.dp.toPx()), Size(size.width, 2.dp.toPx()))
        for (side in listOf(.05f, .95f)) {
            drawCircle(ink, 2.1.dp.toPx(), Offset(size.width * side, center.y))
        }
    }
}

/** A bundle of strands for each nutrient. Heavier bundles take more turns. An unknown amount leaves the paper untouched. */
@Composable
internal fun Ribbons(macros: List<PostedMacro>, ground: ShareGround, modifier: Modifier) {
    val most = macros.mapNotNull { it.grams }.maxOrNull() ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        macros.filter { it.grams != null }.forEachIndexed { index, macro ->
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = Edge), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(macro.name, color = ground.ink, style = WordStyle)
                    Text(macro.amount, color = ground.figure, style = bigFigure(22.sp))
                }
                val amount = macro.grams
                if (amount != null && amount > 0) Canvas(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                    val turns = .5f + (amount / most).toFloat() * 2.5f
                    val step = size.height * .067f
                    repeat(13) { line ->
                        val path = Path()
                        for (i in 0..144) {
                            val x = i / 144f
                            val wave = sin((x * turns + .067 * index + line * .032) * 2 * PI).toFloat()
                            val y = center.y + (line - 6) * step * .56f + size.height * .235f * wave
                            if (i == 0) path.moveTo(0f, y) else path.lineTo(x * size.width, y)
                        }
                        drawPath(path, ground.figure.copy(alpha = .55f + .45f * line / 12), style = Stroke(.61f * step))
                    }
                }
            }
        }
    }
}
