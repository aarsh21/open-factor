package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun PhotoPositionSlot(
    modifier: Modifier,
    position: PhotoPosition,
    reference: String,
    store: ProgressPhotoStore,
    enabled: Boolean,
    menuOpen: Boolean,
    onTake: () -> Unit,
    onPick: () -> Unit,
    onView: () -> Unit,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(position.label, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        val emptyOutline = OF.muted
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(OF.elevated)
                .drawBehind {
                    if (reference.isEmpty())
                        drawRoundRect(
                            color = emptyOutline,
                            cornerRadius = CornerRadius(10.dp.toPx()),
                            style =
                                Stroke(
                                    width = 2.dp.toPx(),
                                    pathEffect =
                                        PathEffect.dashPathEffect(
                                            floatArrayOf(
                                                6.dp.toPx(),
                                                4.dp.toPx(),
                                            )
                                        ),
                                ),
                        )
                }
                .clickable(enabled = enabled) {
                    if (reference.isEmpty()) onTake() else onView()
                }
                .semantics {
                    contentDescription =
                        if (reference.isEmpty()) "Add ${position.label} photo"
                        else "View ${position.label} photo"
                },
            contentAlignment = Alignment.Center,
        ) {
            if (reference.isEmpty())
                Icon(
                    Icons.Rounded.PersonOutline,
                    null,
                    Modifier.size(40.dp),
                    tint = OF.muted,
                )
            else
                PhotoImage(
                    store,
                    reference,
                    null,
                    Modifier.fillMaxSize(),
                )
        }
        Row {
            IconButton({ onTake() }, enabled = enabled) {
                Icon(Icons.Rounded.PhotoCamera, "Take ${position.label} photo")
            }
            Box {
                IconButton({ onOpenMenu() }, enabled = enabled) {
                    Icon(Icons.Rounded.MoreHoriz, "${position.label} photo options")
                }
                DropdownMenu(menuOpen, { onDismissMenu() }) {
                    DropdownMenuItem(
                        text = { Text(if (reference.isEmpty()) "Choose from library" else "Replace from library") },
                        leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) },
                        onClick = { onDismissMenu(); onPick() },
                    )
                    if (reference.isNotEmpty()) DropdownMenuItem(
                        text = { Text("Remove photo") },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                        onClick = {
                            onDismissMenu()
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}
