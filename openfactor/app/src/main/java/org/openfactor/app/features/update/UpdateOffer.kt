package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** True while a newer version waits: the way to Settings then carries a dot. */
internal val LocalUpdateWaiting = staticCompositionLocalOf { false }

/**
 * Looks once in a while and says so once: not in the middle of a workout, nor on a page someone went to on purpose, so [mayAsk] is for the shell to say.
 */
@Composable
internal fun UpdateOffer(center: UpdateCenter, mayAsk: Boolean, onUpdate: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(center) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // The app comes first; this can wait until it has settled.
            delay(3_000)
            center.lookNowAndThen()
        }
    }
    val found = center.state.collectAsState().value as? UpdateState.Found
    var offering by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(found, mayAsk) {
        if (found != null && mayAsk && offering.isEmpty() && center.shouldAsk(found.update)) { center.asked(found.update); offering = found.update.version.toString() }
    }
    if (!mayAsk) return
    val update = found?.update?.takeIf { it.version.toString() == offering } ?: return
    FoodSheet({ offering = "" }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            FitText("${update.version} is out", PosterTitle.copy(fontSize = 56.sp), Modifier.semantics { heading() })
            val changes = remember(update) { update.notes.filter { it.version > center.installed && it.version <= update.version }.flatMap { it.changes } }
            Column(Modifier.padding(top = 10.dp)) { changes.take(LINES).forEach { Text(it.title, Modifier.padding(vertical = 5.dp), style = MaterialTheme.typography.titleMedium) } }
            if (changes.size > LINES) Text("and ${changes.size - LINES} more", Modifier.padding(vertical = 5.dp), color = OF.muted, style = MaterialTheme.typography.titleMedium)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PrimaryAction("Update · ${update.bytes.megabytes()}", { offering = ""; center.fetch(); onUpdate() })
            TextButton({ offering = "" }, Modifier.padding(top = 4.dp)) { Text("Not now", color = OF.muted) }
        }
    }
}

/** A dot on the way to Settings, where the update waits. */
@Composable
internal fun Modifier.updateDot(): Modifier {
    val dot = OF.accent
    return if (!LocalUpdateWaiting.current) this else semantics { stateDescription = "An update is waiting" }.drawWithContent {
        drawContent()
        drawCircle(dot, 4.dp.toPx(), Offset(if (layoutDirection == LayoutDirection.Ltr) size.width - 1.dp.toPx() else 1.dp.toPx(), 1.dp.toPx()))
    }
}

private const val LINES = 4
