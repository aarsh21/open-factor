package org.openfactor.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun ProgressPhotoHistory(
    records: List<ProgressPhotoRecord>,
    store: ProgressPhotoStore,
    onEdit: (String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (records.isNotEmpty()) item { PrimaryAction("Log photos", { onEdit("") }, icon = Icons.Rounded.Add) }
        if (records.isNotEmpty()) item {
            Text(
                "They stay on this phone, and in the backups you save.",
                color = OF.muted,
            )
        }
        if (records.isEmpty())
            item {
                EmptyContent(
                    "No photos yet",
                    "Take a front, side or back photo now and then. They stay on this phone, and in the backups you save.",
                    "Log photos",
                    { onEdit("") },
                    loud = true,
                )
            }
        items(records.sortedByDescending { it.date }, key = { it.id }) { record ->
            OpenRows(Modifier.actionRow { onEdit(record.id) }.semantics { contentDescription = "Edit photos ${record.date}" }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            record.date.toString(),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Icon(Icons.Rounded.Edit, null)
                    }
                    if (record.notes.isNotBlank()) Text(record.notes, color = OF.muted, maxLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoPosition.entries.forEach { position ->
                            Column(
                                Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(position.label, style = MaterialTheme.typography.labelLarge)
                                val reference = record.photos[position]
                                if (reference != null)
                                    PhotoImage(
                                        store,
                                        reference,
                                        position.label,
                                        Modifier.fillMaxWidth().aspectRatio(.75f),
                                    )
                                else
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(.75f),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "Not added",
                                            color = OF.muted,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                            }
                        }
                    }
                }
            }
        }
    }
}
