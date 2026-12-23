package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** One dish of the example, with the energy the app's own food list gives for it. */
internal class Served(val food: String, val name: String, val measure: String, val count: Double, val amount: String, val kcal: Int)
internal val ExampleMeal = listOf(
    Served("of:roti", "Roti", "roti", 2.0, "× 2", 203),
    Served("of:dal-tadka", "Dal tadka", "katori", 1.0, "1 katori", 125),
    Served("of:rice_cooked", "Rice", "katori", 1.0, "1 katori", 130),
)

/**
 * What connecting buys, shown instead of said: a thali on the food plane is read dish by dish, and each takes its line
 * in the log. It plays once. Connected, the plane says who will do the reading.
 */
@Composable
internal fun AssistStep(reader: AiConnection?, modifier: Modifier, onConnect: () -> Unit) {
    val feel = LocalFeel.current
    val motion = LocalAppMotionEnabled.current
    val ink = OF.onFood
    val plane = OF.food
    var seen by rememberSaveable { mutableStateOf(false) }
    val whole = ExampleMeal.size.toFloat()
    val read = remember { Animatable(if (seen || !motion || reader != null) whole else 0f) }
    val served = remember { Animatable(if (seen || !motion) 1f else 0f) }
    LaunchedEffect(motion, reader != null) {
        if (!motion || reader != null || seen) { served.snapTo(1f); read.snapTo(whole); seen = true; return@LaunchedEffect }
        // The plane floods first; the plate lands on it.
        delay(260)
        served.animateTo(1f, tween(AppMotion.Surface, easing = AppMotion.EaseOut))
        delay(420)
        ExampleMeal.indices.forEach { dish -> read.animateTo(dish + 1f, tween(420, easing = AppMotion.EaseOut)); delay(260) }
        seen = true
    }
    fun touch() { feel.play(Touch.KEY); onConnect() }
    BoxWithConstraints(modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = ::touch).clearAndSetSemantics {
        contentDescription = if (reader != null) reader.label else "A photo of 2 rotis, dal tadka and rice becomes 458 kcal"
        stateDescription = if (reader != null) "Connected" else "Not connected"
        liveRegion = LiveRegionMode.Polite; role = Role.Button; onClick { touch(); true }
    }) {
        val short = maxHeight < 330.dp
        // Large letters on a small phone: the plate and the total say it without the lines between them.
        val tight = maxHeight < with(LocalDensity.current) { 21.sp.toDp() } * ExampleMeal.size + 110.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = if (short) 10.dp else 22.dp, bottom = if (short) 8.dp else 18.dp)) {
            Spacer(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = served.value; val size = .92f + .08f * served.value; scaleX = size; scaleY = size }
                .drawBehind { thali(ink, plane) { dish -> (read.value - dish).coerceIn(0f, 1f) } })
            Spacer(Modifier.height(if (short) 6.dp else 16.dp))
            if (reader != null) Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    FitText(reader.label, PosterTitle.copy(fontSize = 64.sp), color = ink)
                    Text(reader.model.name, color = ink, style = MaterialTheme.typography.bodyMedium)
                }
                Icon(Icons.Rounded.Check, null, Modifier.padding(start = 12.dp, bottom = 4.dp).size(32.dp), tint = ink)
            } else {
                val line = MaterialTheme.typography.titleMedium.copy(color = ink, fontSize = if (short) 15.sp else 19.sp, lineHeight = if (short) 21.sp else 28.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
                if (!tight) ExampleMeal.forEachIndexed { dish, food ->
                    Row(Modifier.fillMaxWidth().graphicsLayer { val here = (read.value - dish).coerceIn(0f, 1f); alpha = here; translationY = (1 - here) * 10.dp.toPx() }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(food.name, style = line)
                        Text(food.amount, Modifier.weight(1f), style = line.copy(fontWeight = FontWeight.Normal))
                        Text("${food.kcal}", style = line)
                    }
                }
                val total by remember { derivedStateOf { ExampleMeal.withIndex().sumOf { (dish, food) -> food.kcal * (read.value - dish).coerceIn(0f, 1f).toDouble() }.roundToInt() } }
                Row(Modifier.graphicsLayer { alpha = read.value.coerceIn(0f, 1f) }) {
                    FitText("$total", bigFigure(if (tight) with(LocalDensity.current) { 52.dp.toSp() } else if (short) 52.sp else 84.sp), Modifier.weight(1f, fill = false).alignByBaseline(), ink)
                    Text("kcal", Modifier.alignByBaseline().padding(start = 8.dp), color = ink, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

/** Two rotis, a katori of dal and a mound of rice, cut from the plane's own ink. A dish that was read stands out solid. */
private fun DrawScope.thali(ink: Color, plane: Color, read: (Int) -> Float) {
    val r = size.minDimension / 2
    val middle = Offset(size.width / 2, size.height / 2)
    fun at(x: Float, y: Float) = middle + Offset(x * r, y * r)
    fun solid(dish: Int) = ink.copy(alpha = .26f + .74f * read(dish))
    /** It lifts a little as it is recognised, and settles. */
    fun lift(dish: Int) = 1f + .07f * sin(read(dish) * PI).toFloat()
    drawCircle(ink.copy(alpha = .13f), r, middle)
    drawCircle(ink.copy(alpha = .16f), r * .93f, middle, style = Stroke(r * .02f))
    // The one below shows as an edge.
    val roti = r * .43f * lift(0)
    drawCircle(solid(0), roti, at(-.3f, .3f))
    drawCircle(plane, roti * 1.06f, at(-.38f, .1f))
    drawCircle(ink.copy(alpha = .13f), roti * 1.06f, at(-.38f, .1f))
    drawCircle(solid(0), roti, at(-.38f, .1f))
    listOf(Triple(-.52f, -.05f, .045f), Triple(-.3f, .02f, .06f), Triple(-.46f, .24f, .055f), Triple(-.22f, .22f, .035f), Triple(-.36f, -.14f, .03f), Triple(-.6f, .14f, .03f))
        .forEach { (x, y, spot) -> drawCircle(plane.copy(alpha = .85f), r * spot, at(x, y)) }
    fun bowl(x: Float, y: Float, dish: Int, inside: () -> Unit) {
        drawCircle(ink.copy(alpha = .2f), r * .33f, at(x, y))
        drawCircle(plane, r * .28f, at(x, y))
        drawCircle(solid(dish), r * .27f * lift(dish), at(x, y))
        inside()
    }
    bowl(.42f, -.42f, 1) {
        listOf(Triple(.34f, -.5f, .03f), Triple(.5f, -.44f, .022f), Triple(.4f, -.32f, .026f), Triple(.53f, -.55f, .018f), Triple(.29f, -.37f, .018f)).forEach { (x, y, seed) -> drawCircle(plane, r * seed, at(x, y)) }
        drawArc(plane, 200f, 95f, false, at(.42f - .19f, -.42f - .19f), androidx.compose.ui.geometry.Size(r * .38f, r * .38f), style = Stroke(r * .022f, cap = StrokeCap.Round))
    }
    bowl(.44f, .4f, 2) {
        // Sunflower order: grains that never line up and never crowd.
        repeat(34) { grain ->
            val turn = grain * 2.39996f
            val out = .235f * kotlin.math.sqrt(grain / 34f)
            val from = at(.44f + out * cos(turn), .4f + out * sin(turn))
            val lean = turn * 1.7f
            val half = Offset(cos(lean), sin(lean)) * (r * .02f)
            drawLine(plane, from - half, from + half, r * .014f, StrokeCap.Round)
        }
    }
}
