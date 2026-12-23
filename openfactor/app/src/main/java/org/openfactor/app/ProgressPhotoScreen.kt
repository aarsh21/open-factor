package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** The dashboard's way to the photos: when the last one was taken, and nothing to look at. That page is open in the gym. */
@Composable
internal fun PhotoLine(records: List<ProgressPhotoRecord>, today: LocalDate, onOpen: () -> Unit) {
    val last = remember(records, today) { records.map { it.date }.filter { it <= today }.maxOrNull() }
    Row(Modifier.fillMaxWidth().actionRow(onClick = onOpen).heightIn(min = 56.dp).padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
        Text("Progress photos", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (last != null) Text(last.dayTitle(today), color = OF.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(start = 6.dp), tint = OF.muted)
    }
}

/**
 * Every day that was photographed, newest first, the pictures as large as the screen allows. Today stands first with a
 * place for each pose: an empty one opens the camera, and the photo taken fills it.
 */
@Composable
internal fun ProgressPhotoHistory(records: List<ProgressPhotoRecord>, poses: List<PhotoPosition>, store: ProgressPhotoStore, onTake: (PhotoPosition) -> Unit, onEdit: (String) -> Unit) {
    val today = rememberToday()
    val now = records.of(today)
    val earlier = remember(records, now?.id) { records.filter { it.id != now?.id }.sortedByDescending { it.date } }
    if (poses.isEmpty() && records.isEmpty()) {
        Box(Modifier.padding(horizontal = Gutter)) { EmptyContent("No photos", "Front, Side and Back are hidden in Data visibility.") }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 112.dp)) {
        if (now != null || poses.isNotEmpty()) item(key = "today") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                PhotoDay(today, today, now?.notes.orEmpty(), if (now == null) Modifier else Modifier.actionRow { onEdit(now.id) }.semantics { contentDescription = "Edit photos ${now.date}" })
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    PhotoPosition.entries.filter { it in poses || now?.photos?.contains(it) == true }.forEach { position ->
                        val taken = now?.photos?.get(position)
                        val place = Modifier.weight(1f).aspectRatio(.75f)
                        if (now != null && taken != null) PhotoImage(store, taken, "${position.label} photo", place.clickable(role = Role.Button) { onEdit(now.id) }, ContentScale.Crop)
                        else PosePlace(position, "Take ${position.label} photo", place) { onTake(position) }
                    }
                }
            }
        }
        items(earlier, key = { it.id }) { record ->
            Column(Modifier.fillMaxWidth().padding(top = 24.dp).actionRow { onEdit(record.id) }.semantics { contentDescription = "Edit photos ${record.date}" }) {
                PhotoDay(record.date, today, record.notes)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    PhotoPosition.entries.forEach { position ->
                        record.photos[position]?.let { PhotoImage(store, it, position.label, Modifier.weight(1f).aspectRatio(.75f), ContentScale.Crop) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoDay(day: LocalDate, today: LocalDate, notes: String, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 6.dp, bottom = 10.dp)) {
    FitText(day.dayTitle(today), PosterTitle.copy(fontSize = 36.sp), Modifier.semantics { heading() })
    if (notes.isNotBlank()) Text(notes, Modifier.padding(top = 2.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

/** Where a pose will be: its name, and the camera it opens. */
@Composable
internal fun PosePlace(position: PhotoPosition, description: String, modifier: Modifier, enabled: Boolean = true, onTake: () -> Unit) =
    Column(modifier.background(OF.elevated).clickable(enabled, role = Role.Button, onClick = onTake).semantics { contentDescription = description }.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Icon(Icons.Rounded.PhotoCamera, null, Modifier.align(Alignment.End).size(24.dp))
        FitText(position.label, PosterTitle.copy(fontSize = 30.sp))
    }
