package org.openfactor.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.delay

/**
 * The provider's name on a stripe of the food colour, the way the first run draws what is not chosen yet. The stripe
 * leans out while a key is tried and floods the plane once it works.
 */
@Composable
internal fun ProviderPlane(name: String, detail: String, connected: Boolean, trying: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalAppMotionEnabled.current
    var sway by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(trying, motion) {
        sway = if (trying) .3f else 0f
        while (trying && motion) { delay(700); sway = if (sway > .2f) .14f else .3f }
    }
    val share by animateFloatAsState(if (connected) 1f else sway, if (motion) spring(if (connected) .82f else 1f, if (connected) 340f else 90f) else snap(), label = "provider plane")
    var area by remember { mutableStateOf(Rect.Zero) }
    val edge = with(LocalDensity.current) { 10.dp.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun filled(size: Size): Rect {
        val width = edge + (size.width - edge) * share.coerceIn(0f, 1f)
        return if (rtl) Rect(size.width - width, 0f, size.width, size.height) else Rect(0f, 0f, width, size.height)
    }
    val color = OF.food
    Box(modifier.fillMaxWidth().onGloballyPositioned { area = Rect(it.positionInRoot(), it.size.toSize()) }
        .drawBehind { filled(size).let { drawRect(color, Offset(it.left, it.top), it.size) } }) {
        OnPlane({ filled(area.size).translate(area.topLeft) }, OF.onFood, MaterialTheme.colorScheme.onSurface, Modifier.fillMaxSize()) { ink ->
            Box(Modifier.fillMaxSize().padding(start = 28.dp, end = 20.dp, top = 14.dp, bottom = 14.dp), contentAlignment = Alignment.BottomStart) {
                Column {
                    FitText(name, PosterTitle.copy(fontSize = 68.sp), Modifier.semantics { heading() }, color = ink)
                    if (detail.isNotEmpty()) Text(detail, color = ink, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
