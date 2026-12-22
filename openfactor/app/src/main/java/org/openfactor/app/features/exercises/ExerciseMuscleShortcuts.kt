package org.openfactor.app

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ExerciseMuscleShortcuts(
    muscle: String,
    onSelectMuscle: (String) -> Unit,
) {
    Row(
        Modifier.horizontalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val muscles =
            listOf(
                "Chest",
                "Quads",
                "Upper Back",
                "Glutes",
                "Lats",
                "Biceps",
                "Triceps",
                "Hamstrings",
                "Abs",
                "Calves",
                "Side Delts",
            )
        muscles.forEach { m ->
            Column(
                Modifier.width(72.dp).selectable(muscle == m, role = Role.Button) {
                    onSelectMuscle(m)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.border(
                        2.dp,
                        if (muscle == m) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                        RoundedCornerShape(10.dp),
                    )
                ) {
                    MuscleImage(m, Modifier.size(72.dp))
                }
                Text(
                    m,
                    Modifier.padding(top = 4.dp),
                    fontSize = 12.sp,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (muscle == m) MaterialTheme.colorScheme.onSurface else OF.muted,
                )
            }
        }
    }
}
