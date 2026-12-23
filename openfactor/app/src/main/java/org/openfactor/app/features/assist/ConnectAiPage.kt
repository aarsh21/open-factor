package org.openfactor.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/** Connecting in the middle of something else: the first run, a search, or a meal whose key was refused. */
@Composable
internal fun ConnectAiPage(assistant: MealAssistant, notes: FoodNotes? = null, onClose: () -> Unit) =
    FullPage(onClose) { ConnectAi(assistant, onClose, notes, onClose) }

/** Off, or who reads meals now. */
@Composable
internal fun AiSettingsRow(assistant: MealAssistant, onClick: () -> Unit) {
    val state by assistant.state.collectAsState()
    SettingsRow(Icons.Rounded.PhotoCamera, "Log with AI", when (val now = state) {
        AiState.Off -> "Off"
        is AiState.On -> now.connection.label
        is AiState.Lost -> "${now.connection.label} needs its key again"
    }, onClick = onClick)
}
