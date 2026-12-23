package org.openfactor.app

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Which version this is, what it brought, and the next one when there is one. */
@Composable
internal fun UpdateScreen(center: UpdateCenter, onBack: () -> Unit) = FullPage(onBack) {
    val context = LocalContext.current
    val state by center.state.collectAsState()
    val automatic by center.automatic.collectAsState()
    val here = remember { center.notes() }
    val coming = state.update
    // Everything between this version and the next: skipping one does not mean missing what it brought.
    val releases = remember(coming, here) { if (coming == null) here else coming.notes.filter { it.version > center.installed && it.version <= coming.version } + here }
    LaunchedEffect(Unit) { if (center.possible && automatic && state.update == null) center.look() }
    Column(Modifier.fillMaxSize()) {
        PageHeading("What’s new", onBack)
        LazyColumn(Modifier.weight(1f).testTag("Updates"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "version") { VersionPlane(state, center.installed, state.line(center.possible)) }
            items(releases, key = { "${it.version}" }) { release ->
                Column(Modifier.padding(horizontal = Gutter)) {
                    // The plane has already said which version comes first.
                    if (release.version != (coming?.version ?: center.installed)) Text("${release.version}", Modifier.padding(top = 34.dp).semantics { heading() },
                        color = OF.muted, style = MaterialTheme.typography.titleMedium)
                    Changes(release.changes, MaterialTheme.colorScheme.onSurface, OF.muted)
                }
            }
            if (center.possible) item(key = "automatic") {
                Column(Modifier.padding(horizontal = Gutter).padding(top = 34.dp)) {
                    PreferenceSwitch("Look for new versions", "Once a day, on GitHub", automatic, center::setAutomatic)
                }
            }
        }
        if (center.possible) UpdateAction(state, automatic, center) {
            center.installer()?.let { intent -> try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { } }
        }
    }
}

@Composable
private fun UpdateAction(state: UpdateState, automatic: Boolean, center: UpdateCenter, onInstall: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp)
    when (state) {
        is UpdateState.Found -> PrimaryAction("Update", center::fetch, modifier)
        is UpdateState.Getting -> QuietAction("Stop", null, center::stop, modifier)
        is UpdateState.Ready -> PrimaryAction("Install", onInstall, modifier)
        is UpdateState.Stuck -> if (state.update != null) PrimaryAction("Try again", center::fetch, modifier) else QuietAction("Try again", null, { center.look() }, modifier)
        // When it looks by itself, opening the page was the question.
        UpdateState.Quiet, UpdateState.Newest -> if (!automatic) QuietAction("Look for a new version", null, { center.look() }, modifier)
        UpdateState.Looking -> Unit
    }
}

private fun UpdateState.line(possible: Boolean): String = when (this) {
    is UpdateState.Found -> "Out now · ${update.bytes.megabytes()}"
    is UpdateState.Getting -> "Getting ${update.version}"
    is UpdateState.Ready -> "Ready to install"
    is UpdateState.Stuck -> problem.says
    UpdateState.Looking -> "Looking for a newer one"
    UpdateState.Newest -> "You have the newest version"
    UpdateState.Quiet -> if (possible) "On this phone" else "Your own build"
}

/** What changed, in the words of the person using it: the thing itself first, large enough to skim. */
@Composable
internal fun Changes(changes: List<Change>, ink: Color, quiet: Color, each: (Int) -> Modifier = { Modifier }) = changes.forEachIndexed { at, change ->
    Column(each(at).fillMaxWidth().padding(top = if (at == 0) 22.dp else 20.dp).semantics(mergeDescendants = true) { }) {
        Text(change.title, color = ink, style = MaterialTheme.typography.titleLarge, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
        if (change.text.isNotEmpty()) Text(change.text, Modifier.padding(top = 2.dp), color = quiet, style = MaterialTheme.typography.bodyLarge)
    }
}
