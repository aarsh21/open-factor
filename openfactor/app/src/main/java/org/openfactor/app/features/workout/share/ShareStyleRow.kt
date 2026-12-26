package org.openfactor.app

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val Small = 62.dp
private val Cell = 48.dp

/** Every picture, small and exactly as it will be: what is chosen from is what is sent. */
@Composable
internal fun <S : Enum<S>> ShareStyleRow(styles: List<S>, pages: PagerState, shape: ShareShape, label: (S) -> String, modifier: Modifier = Modifier, picture: @Composable (S) -> Unit) {
    val scope = rememberCoroutineScope()
    val motion = LocalAppMotionEnabled.current
    val feel = LocalFeel.current
    val list = rememberLazyListState(pages.currentPage)
    val wide = Small * (ShareWidth / shape.height)
    val cell = maxOf(Cell, wide + 8.dp)
    LaunchedEffect(pages) {
        var before = pages.currentPage
        snapshotFlow { pages.currentPage }.collect { if (it != before) feel.play(Touch.KEY); before = it }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The one in front stands in the middle, with what comes before and after it on both sides.
        val aside = with(LocalDensity.current) { (Gutter - 6.dp - (maxWidth - cell) / 2).roundToPx() }
        LaunchedEffect(pages, list, aside) {
            // The latest one only: a finger on the row stops it for this picture, not for the next.
            snapshotFlow { pages.targetPage }.collectLatest { page -> withFrameNanos { }; if (motion) list.animateScrollToItem(page, aside) else list.scrollToItem(page, aside) }
        }
        LazyRow(Modifier.fillMaxWidth().testTag("share-styles").selectableGroup(), list, PaddingValues(horizontal = Gutter - 6.dp), horizontalArrangement = Arrangement.Center) {
            itemsIndexed(styles, { _, style -> style }) { at, style ->
                val chosen = at == pages.currentPage
                val near by animateFloatAsState(if (chosen) 1f else 0f, if (motion) tween(AppMotion.State) else snap(), label = "Chosen picture")
                Box(Modifier.width(cell).height(Small + 6.dp).selectable(chosen, role = Role.Tab) {
                    scope.launch { if (motion) pages.animateScrollToPage(at, animationSpec = spring(Spring.DampingRatioNoBouncy, 500f)) else pages.scrollToPage(at) }
                }.semantics { contentDescription = label(style) }, Alignment.Center) {
                    // Drawn once and kept: turning the page does not draw all of them again.
                    Box(Modifier.graphicsLayer { alpha = .55f + .45f * near; scaleX = .86f + .14f * near; scaleY = scaleX; compositingStrategy = CompositingStrategy.Offscreen }
                        .width(wide).height(Small).clip(RoundedCornerShape(6.dp)).clearAndSetSemantics { }) { picture(style) }
                }
            }
        }
    }
}
