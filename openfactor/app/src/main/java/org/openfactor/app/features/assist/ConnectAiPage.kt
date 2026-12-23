package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** Connecting in the middle of something else: the first run, a search, or a meal whose key was refused. */
@Composable
internal fun ConnectAiPage(assistant: MealAssistant, notes: FoodNotes? = null, onClose: () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val page = OF.background
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { window ->
            SideEffect {
                window.setDimAmount(0f)
                val light = page.luminance() > .5f
                WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().background(page).systemBarsPadding()) { ConnectAi(assistant, onClose, notes, onClose) }
        }
    }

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
