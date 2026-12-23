package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** The poses this person keeps, in the order they are taken. */
internal fun Preferences.photoPositions() = PhotoPosition.entries.filter { dataVisibility.isVisible(it.key + "Photo") }

internal fun List<ProgressPhotoRecord>.lastTaken(position: PhotoPosition, today: LocalDate): ProgressPhotoRecord? =
    filter { position in it.photos && !it.date.isAfter(today) }.maxByOrNull { it.date }

/**
 * Front, side and back from edge to edge, each saying when it was last taken and one touch from the camera. Taken today,
 * a stretch wears the colour of training. The photos themselves stay on their own page: this one is open in the gym.
 */
@Composable
internal fun PhotoStretches(data: AppData, today: LocalDate, onAll: () -> Unit, onPose: (record: String, position: PhotoPosition, take: Boolean) -> Unit) = Column {
    Row(Modifier.fillMaxWidth().then(if (data.progressPhotos.isEmpty()) Modifier else Modifier.actionRow(onClick = onAll).semantics { contentDescription = "All progress photos" })
        .heightIn(min = 48.dp).padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
        Text("Progress photos", Modifier.weight(1f).semantics { heading() }, style = SectionStyle)
        if (data.progressPhotos.isNotEmpty()) Icon(Icons.Rounded.ChevronRight, null, tint = OF.muted)
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        data.preferences.photoPositions().forEach { position ->
            val last = remember(data.progressPhotos, today, position) { data.progressPhotos.lastTaken(position, today) }
            val done = last?.date == today
            val current = (if (done) last else data.progressPhotos.firstOrNull { it.date == today })?.id.orEmpty()
            val ink = if (done) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            Column(Modifier.weight(1f).fillMaxHeight().background(if (done) OF.accent else OF.card).clickable { onPose(current, position, !done) }
                .clearAndSetSemantics {
                    contentDescription = if (done) "${position.label} photo" else "Take ${position.label} photo"; role = Role.Button
                    stateDescription = last?.date?.dayTitle(today) ?: "None yet"; onClick { onPose(current, position, !done); true }
                }.heightIn(min = 136.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Icon(if (done) Icons.Rounded.Check else Icons.Rounded.Add, null, Modifier.align(Alignment.End).size(24.dp), tint = ink)
                Column {
                    FitText(position.label, PosterTitle.copy(fontSize = 32.sp), color = ink)
                    // One line for all three, so the names stay level.
                    Text(last?.date?.dayTitle(today).orEmpty(), color = if (done) ink else OF.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
        }
    }
}
