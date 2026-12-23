package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One pose: empty it is a stretch that opens the camera, taken it is the photo. Everything else is behind one button. */
@Composable
internal fun PhotoPositionSlot(
    modifier: Modifier, position: PhotoPosition, reference: String, store: ProgressPhotoStore, enabled: Boolean, menuOpen: Boolean,
    onTake: () -> Unit, onPick: () -> Unit, onView: () -> Unit, onOpenMenu: () -> Unit, onDismissMenu: () -> Unit, onRemove: () -> Unit,
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val empty = reference.isEmpty()
    Box(Modifier.fillMaxWidth().aspectRatio(.75f).background(OF.elevated).clickable(enabled = enabled) { if (empty) onTake() else onView() }
        .semantics { contentDescription = if (empty) "Add ${position.label} photo" else "View ${position.label} photo" }) {
        if (!empty) PhotoImage(store, reference, null, Modifier.fillMaxSize(), ContentScale.Crop)
        else Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(Icons.Rounded.PhotoCamera, null, Modifier.align(Alignment.End).size(24.dp))
            FitText(position.label, PosterTitle.copy(fontSize = 30.sp))
        }
    }
    if (empty) IconButton(onPick, enabled = enabled) { Icon(Icons.Rounded.PhotoLibrary, "Choose ${position.label} photo", tint = OF.muted) }
    else Box {
        IconButton(onOpenMenu, enabled = enabled) { Icon(Icons.Rounded.MoreHoriz, "${position.label} photo options") }
        DropdownMenu(menuOpen, onDismissMenu) {
            DropdownMenuItem({ Text("Take again") }, { onDismissMenu(); onTake() }, leadingIcon = { Icon(Icons.Rounded.PhotoCamera, null) })
            DropdownMenuItem({ Text("Replace from library") }, { onDismissMenu(); onPick() }, leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, null) })
            DropdownMenuItem({ Text("Remove photo") }, { onDismissMenu(); onRemove() }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) })
        }
    }
}
