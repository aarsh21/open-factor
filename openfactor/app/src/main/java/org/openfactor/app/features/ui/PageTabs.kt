package org.openfactor.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlinx.coroutines.launch

/**
 * The parts of one page, side by side. Each name is as wide as it needs to be, so none is ever broken in two; when
 * they outgrow the screen the row slides. The pill is where the page is: it follows a finger that swipes the page,
 * stretches from one name to the next, and turns each letter over exactly where its edge crosses it.
 */
@Composable
internal fun PageTabs(names: List<String>, pages: PagerState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val motion = LocalAppMotionEnabled.current
    val haptics = LocalHapticFeedback.current
    val scroll = rememberScrollState()
    val slots = remember { mutableStateMapOf<Int, Rect>() } // By place, and as many as there are names now.
    val last = rememberUpdatedState(names.lastIndex)
    val fill = MaterialTheme.colorScheme.onSurface
    LaunchedEffect(pages) {
        var before = pages.currentPage
        snapshotFlow { pages.currentPage }.collect { page ->
            if (page != before) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            before = page
        }
    }
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val margin = with(LocalDensity.current) { Gutter.toPx() }
    LaunchedEffect(pages, scroll, ltr) {
        snapshotFlow { Triple(slots[pages.targetPage.coerceAtMost(last.value)] ?: Rect.Zero, slots.filterKeys { it <= last.value }.values.maxOfOrNull { it.right } ?: 0f, scroll.viewportSize) }.collect { (slot, end, room) ->
            // Scrolling counts from where reading starts, positions always from the left.
            val middle = margin + if (ltr) slot.center.x else end - slot.center.x
            if (scroll.maxValue > 0) (middle - room / 2f).toInt().let { if (motion) scroll.animateScrollTo(it) else scroll.scrollTo(it) }
        }
    }
    Box(modifier.fillMaxWidth().horizontalScroll(scroll).padding(start = Gutter, end = Gutter, bottom = 8.dp)) { Box { // The names and the pill share one box, so they start at the same edge.
        Row(Modifier.selectableGroup()) {
            names.forEachIndexed { at, name ->
                val press = remember { MutableInteractionSource() }
                TabName(name, OF.muted, Modifier.onPlaced { slots[at] = it.boundsInParent() }.clip(OF.action)
                    .selectable(at == pages.currentPage, press, null, role = Role.Tab) {
                        scope.launch {
                            if (motion) pages.animateScrollToPage(at, animationSpec = spring(Spring.DampingRatioNoBouncy, 500f)) else pages.scrollToPage(at)
                        }
                    })
            }
        }
        Row(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
            val at = (pages.currentPage + pages.currentPageOffsetFraction).coerceIn(0f, names.lastIndex.toFloat())
            val from = slots[floor(at).toInt()] ?: Rect.Zero
            val to = slots[(floor(at).toInt() + 1).coerceAtMost(names.lastIndex)] ?: Rect.Zero
            val part = at - floor(at)
            fun between(a: Float, b: Float) = a + (b - a) * part
            val inset = 4.dp.toPx()
            val pill = Path().apply { addRoundRect(RoundRect(Rect(between(from.left, to.left), inset, between(from.right, to.right), size.height - inset), CornerRadius(size.height / 2))) }
            drawPath(pill, fill)
            clipPath(pill) { this@drawWithContent.drawContent() }
        }) {
            names.forEach { TabName(it, OF.background) }
        }
    } }
}

@Composable
private fun TabName(name: String, color: Color, modifier: Modifier = Modifier) =
    Box(modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.Center) {
        Text(name, color = color, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
    }
