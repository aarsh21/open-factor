package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ProgramTargetSetRow(
    index: Int,
    input: TargetInput,
    maxRir: Int,
    onRemove: () -> Unit,
    onReplace: (TargetInput) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        var openMenu by remember(index) { mutableStateOf(TargetMenu.NONE) }
        Box {
            TextButton(
                { openMenu = TargetMenu.SET },
                Modifier.size(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(OF.elevated),
                contentPadding = PaddingValues(0.dp),
            ) {
                Text("${index + 1}")
            }
            DropdownMenu(openMenu == TargetMenu.SET, { openMenu = TargetMenu.NONE }) {
                DropdownMenuItem(
                    text = { Text("Remove set") },
                    onClick = {
                        onRemove()
                        openMenu = TargetMenu.NONE
                    },
                )
            }
        }
        TextField(
            input.min,
            { onReplace(input.copy(min = it)) },
            Modifier.weight(1f).semantics {
                contentDescription = "Target set ${index + 1} minimum reps"
            },
            placeholder = { Text("Optional", fontSize = 11.sp) },
            shape = RoundedCornerShape(8.dp),
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = OF.elevated,
                    unfocusedContainerColor = OF.elevated,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            singleLine = true,
            isError = !input.valid(maxRir),
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        TextField(
            input.max,
            { onReplace(input.copy(max = it)) },
            Modifier.weight(1f).semantics {
                contentDescription = "Target set ${index + 1} maximum reps"
            },
            placeholder = { Text("Optional", fontSize = 11.sp) },
            shape = RoundedCornerShape(8.dp),
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = OF.elevated,
                    unfocusedContainerColor = OF.elevated,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            singleLine = true,
            isError = !input.valid(maxRir),
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Box {
            TextButton(
                { openMenu = TargetMenu.RIR },
                Modifier.size(48.dp)
                    .clip(RoundedCornerShape(50))
                    .background(OF.elevated)
                    .semantics {
                        contentDescription =
                            "Target set ${index + 1} RIR: ${input.rir.ifEmpty { "not set" }}"
                    },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(input.rir.ifEmpty { "–" })
            }
            DropdownMenu(openMenu == TargetMenu.RIR, { openMenu = TargetMenu.NONE }) {
                (listOf("") + (0..maxRir).map { it.toString() }).forEach { value ->
                    DropdownMenuItem(
                        text = { Text(value.ifEmpty { "Not set" }) },
                        onClick = {
                            onReplace(input.copy(rir = value))
                            openMenu = TargetMenu.NONE
                        },
                    )
                }
            }
        }
    }
}

private enum class TargetMenu { NONE, SET, RIR }
