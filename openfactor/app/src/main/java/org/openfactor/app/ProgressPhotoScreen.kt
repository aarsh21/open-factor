package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Every day that was photographed, newest first, the pictures as large as the screen allows. */
@Composable
fun ProgressPhotoHistory(records: List<ProgressPhotoRecord>, store: ProgressPhotoStore, onEdit: (String) -> Unit) {
    val today = rememberToday()
    val shown = remember(records) { records.sortedByDescending { it.date } }
    LazyColumn(contentPadding = PaddingValues(top = 10.dp, bottom = 112.dp)) {
        item {
            Box(Modifier.padding(horizontal = Gutter)) {
                if (records.isEmpty()) EmptyContent("No photos yet", "They stay on this phone, and in the backups you save.", "Log photos", { onEdit("") }, loud = true)
                else PrimaryAction("Log photos", { onEdit("") }, icon = Icons.Rounded.Add)
            }
        }
        items(shown, key = { it.id }) { record ->
            Column(Modifier.fillMaxWidth().padding(top = 24.dp).actionRow { onEdit(record.id) }.semantics { contentDescription = "Edit photos ${record.date}" }) {
                Column(Modifier.padding(horizontal = Gutter).padding(top = 6.dp, bottom = 10.dp)) {
                    FitText(record.date.dayTitle(today), PosterTitle.copy(fontSize = 36.sp), Modifier.semantics { heading() })
                    if (record.notes.isNotBlank()) Text(record.notes, Modifier.padding(top = 2.dp), color = OF.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    PhotoPosition.entries.forEach { position ->
                        record.photos[position]?.let { PhotoImage(store, it, position.label, Modifier.weight(1f).aspectRatio(.75f), ContentScale.Crop) }
                    }
                }
            }
        }
    }
}
