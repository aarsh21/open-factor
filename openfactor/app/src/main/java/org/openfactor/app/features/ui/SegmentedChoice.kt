package org.openfactor.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Position in slots. A spring keeps its velocity when a second tap retargets it mid-slide. */
@Composable
internal fun slidingPosition(index: Int, label: String): androidx.compose.runtime.State<Float> = animateFloatAsState(
    index.toFloat(),
    if (LocalAppMotionEnabled.current) spring(Spring.DampingRatioNoBouncy, 700f, .001f) else snap(),
    label = label,
)

/**
 * Draws content only inside the sliding pill. Laid over the same content in resting colours, each
 * glyph changes colour exactly where the pill's edge crosses it, so nothing has to cross-fade.
 */
internal fun ContentDrawScope.drawInSlidingPill(position: Float, count: Int, color: Color) {
    val slot = size.width / count
    val left = if (layoutDirection == LayoutDirection.Ltr) position * slot else size.width - (position + 1) * slot
    val pill = Path().apply {
        addRoundRect(RoundRect(Rect(androidx.compose.ui.geometry.Offset(left, 0f), Size(slot, size.height)), CornerRadius(size.height / 2)))
    }
    drawPath(pill, color)
    clipPath(pill) { this@drawInSlidingPill.drawContent() }
}

/** A short, mutually exclusive choice. The thumb moves; the labels never do. There is no thumb until something is chosen. */
@Composable
internal fun <T> SegmentedChoice(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: (String) -> String? = { null },
) {
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val position by slidingPosition(index, "segment thumb")
    val haptics = LocalHapticFeedback.current
    val thumb = OF.elevated
    val alpha = if (enabled) 1f else .5f
    Box(modifier.clip(OF.action).background(OF.card).padding(4.dp).height(IntrinsicSize.Min)) {
        Row(Modifier.fillMaxSize().selectableGroup(), Arrangement.Start) {
            options.forEachIndexed { at, (value, label) ->
                val press = remember { MutableInteractionSource() }
                SegmentLabel(label, OF.muted.copy(alpha = alpha), Modifier.weight(1f).fillMaxHeight().clip(OF.action)
                    .selectable(at == index && selected != null, press, null, enabled, Role.RadioButton) {
                        if (at != index || selected == null) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(value)
                    }.then(description(label)?.let { spoken -> Modifier.semantics { contentDescription = spoken } } ?: Modifier))
            }
        }
        Row(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
            if (selected != null) drawInSlidingPill(position, options.size, thumb.copy(alpha = alpha))
        }) {
            options.forEach { (_, label) ->
                SegmentLabel(label, MaterialTheme.colorScheme.onSurface.copy(alpha = alpha), Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun SegmentLabel(label: String, color: Color, modifier: Modifier) {
    Box(modifier.heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        // A short word shrinks a little before it is ever broken in two.
        if (label.length <= 8) FitText(label, MaterialTheme.typography.labelLarge, color = color, smallest = .6f)
        else Text(label, color = color, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
