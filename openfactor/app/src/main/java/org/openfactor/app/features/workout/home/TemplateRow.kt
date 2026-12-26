package org.openfactor.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One line until it is wanted: name, size, and a start button. Tapping it reveals the exercises. */
@Composable
internal fun TemplateRow(
    routine: Routine,
    catalog: Map<String, Exercise>,
    canStart: Boolean,
    onStart: () -> Unit,
    onExercise: ((String) -> Unit)?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(routine.id) { mutableStateOf(false) }
    var sharing by rememberSaveable(routine.id) { mutableStateOf(false) }
    val canShare = remember(routine, catalog) {
        routine.validationError() == null && routine.prescriptionSource != PrescriptionSource.LEGACY_REPEATED &&
            routine.exerciseIds.all(catalog::containsKey)
    }
    if (sharing && canShare) ShareTemplate(routine, catalog) { sharing = false }
    var menu by remember { mutableStateOf(false) }
    val motion = LocalAppMotionEnabled.current
    val entries = remember(routine, catalog) { routine.effectivePrescriptions().mapNotNull { target ->
        catalog[target.exerciseId]?.let { it to target }
    } }
    val turn by animateFloatAsState(if (expanded) 180f else 0f,
        if (motion) tween(AppMotion.Step, easing = AppMotion.EaseInOut) else snap(), label = "template chevron")
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().actionRow { expanded = !expanded }
                .semantics { stateDescription = if (expanded) "Exercises shown" else "Exercises hidden" }
                .padding(start = Gutter, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(routine.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(routine.outline(), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                    Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp).graphicsLayer { rotationZ = turn }, tint = OF.muted)
                }
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Manage ${routine.name}", tint = OF.muted) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Edit template") }, { menu = false; onEdit() })
                    if (canShare) {
                        DropdownMenuItem({ Text("Share template") }, { menu = false; sharing = true })
                    }
                    DropdownMenuItem({ Text("Delete template") }, { menu = false; onDelete() })
                }
            }
            val press = remember { MutableInteractionSource() }
            if (canStart) FilledTonalIconButton(
                onStart, Modifier.size(48.dp).padding(4.dp).pressFeedback(press), interactionSource = press,
                colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = OF.elevated,
                    contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Icon(Icons.Rounded.PlayArrow, "Start ${routine.name}", Modifier.size(22.dp)) }
        }
        AnimatedVisibility(
            expanded,
            enter = if (motion) expandVertically(tween(AppMotion.Enter, easing = AppMotion.EaseOut)) + fadeIn(tween(AppMotion.State)) else EnterTransition.None,
            exit = if (motion) shrinkVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) + fadeOut(tween(AppMotion.Quick)) else ExitTransition.None,
        ) {
            Column(Modifier.padding(bottom = 8.dp)) {
                entries.forEach { (exercise, target) ->
                    Row(
                        (if (onExercise == null) Modifier else Modifier.actionRow { onExercise(exercise.id) }).fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = Gutter),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ExerciseImage(exercise, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(exercise.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (routine.prescriptions.isNotEmpty()) Text(templateTargetSummary(TemplateTargetInput.from(target)),
                                color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
