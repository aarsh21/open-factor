package org.openfactor.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * The meal from edge to edge, one stretch for each food as long as its energy: the same ribbon the day is drawn with.
 * While the answer is on its way a stretch wanders the open part, and every food that arrives takes its place.
 */
@Composable
internal fun MealRibbon(items: List<MealItem>, waiting: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current
    val spec = if (motion) tween<Float>(AppMotion.Surface, easing = AppMotion.EaseOut) else snap()
    val filled = animateFloatAsState(if (waiting) items.size / (items.size + 1.5f) else 1f, spec, label = "read so far")
    val foods = items.filter { it.serving != null }.map { item ->
        key(item.id) { item.serving!!.let { it.name to animateFloatAsState(it.nutrients.kcal.toFloat(), spec, label = "food") } }
    }
    val wander = remember { Animatable(0f) }
    LaunchedEffect(waiting, motion) {
        if (waiting && motion) wander.animateTo(1f, infiniteRepeatable(tween(1_300, easing = AppMotion.EaseInOut), RepeatMode.Reverse)) else wander.snapTo(0f)
    }
    val measurer = rememberTextMeasurer()
    val ink = OF.onFood
    val name = MaterialTheme.typography.labelMedium.copy(color = ink, fontWeight = FontWeight.SemiBold)
    val track = OF.elevated
    val fill = OF.food
    val page = OF.background
    val height = with(LocalDensity.current) { 40.dp + name.lineHeight.toDp() }
    Spacer(modifier.fillMaxWidth().height(height).clearAndSetSemantics { }.drawBehind {
        drawRect(track)
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun x(from: Float, width: Float) = if (rtl) size.width - from - width else from
        val gap = 3.dp.toPx()
        val total = foods.sumOf { it.second.value.toDouble() }.toFloat()
        var at = 0f
        if (total > 0) foods.forEachIndexed { index, (label, energy) ->
            val width = size.width * filled.value * energy.value / total
            drawRect(fill, Offset(x(at, width), 0f), Size(width, size.height))
            if (index < foods.lastIndex || waiting) drawRect(page, Offset(x(at + width - gap, gap), 0f), Size(gap, size.height))
            val margin = if (index == 0) Gutter.toPx() else 10.dp.toPx()
            // A name that would be cut says nothing, and the rows below have the same words.
            val text = measurer.measure(label.substringBefore(',').substringBefore(" ("), name, maxLines = 1)
            if (text.size.width + margin + gap <= width) drawText(text, topLeft = Offset(x(at + margin, text.size.width.toFloat()), (size.height - text.size.height) / 2))
            at += width
        }
        if (waiting) {
            val room = size.width - at
            val width = room * if (motion) .3f else 1f
            drawRect(fill.copy(alpha = if (motion) 1f else .4f), Offset(x(at + (room - width) * wander.value, width), 0f), Size(width, size.height))
        }
    })
}
