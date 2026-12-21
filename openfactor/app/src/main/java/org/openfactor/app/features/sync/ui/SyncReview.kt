package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private fun workoutCount(count: Int) = if (count == 1) "1 workout" else "$count workouts"

/** A decision about existing local data, not a generic step everyone has to pass through. */
@Composable
internal fun ColumnScope.Review(state: SyncUiState, preview: SyncPreview, sync: SyncActions) {
    val local = workoutCount(preview.localCount)
    val remote = workoutCount(preview.remoteCount)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sync $local from this phone?", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text("${state.username} · ${syncServerName(state.server)}", color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    }
    Panel {
        Fact(Icons.Rounded.CloudUpload, "This sends your finished workouts and notes to the server. The server operator can read them.")
        Fact(Icons.Rounded.PhoneAndroid,
            if (preview.remoteCount == 0) "Your account has no workouts yet. You’ll keep a copy on this phone, even offline."
            else "Your account already has $remote. You’ll see both histories here. If two versions disagree, you choose which to keep.",
            last = true,
        )
    }
    Text("Future workouts, edits and deletions sync across devices. Photos and health data stay on this phone.",
        color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    ErrorNotice(state.error)
    BusyAction("Sync my workouts", "Connecting…", state.busy, true, sync::confirmMerge)
    TextButton(sync::cancelPreview, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy) {
        Text("Cancel sign-in")
    }
}
