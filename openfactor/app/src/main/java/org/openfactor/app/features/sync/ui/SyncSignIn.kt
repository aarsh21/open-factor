package org.openfactor.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun ColumnScope.SignIn(state: SyncUiState, sync: SyncActions, welcome: Boolean = false) {
    val suggested = BuildConfig.SYNC_SERVER
    var server by rememberSaveable { mutableStateOf(state.server.ifBlank { suggested }) }
    var editingServer by rememberSaveable { mutableStateOf(!welcome || suggested.isBlank()) }
    var username by rememberSaveable { mutableStateOf(state.username) }
    // Deliberately not saveable: a password never enters the saved-instance bundle.
    var password by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val address = syncServerAddress(server)
    val ready = address != null && username.isNotBlank() && password.isNotEmpty()
    fun submit() {
        if (!ready || state.busy) return
        focus.clearFocus()
        sync.signIn(address!!, username.trim(), password)
    }

    if (!welcome) StatusHeader(SyncHealth.OFF, "Local only", "Training stays on this device until you connect a server you run.")

    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!editingServer) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow("SERVER")
                        Text(syncServerName(server), style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton(enabled = !state.busy, onClick = {
                        password = ""
                        reveal = false
                        editingServer = true
                    }) { Text("Change") }
                }
            } else SyncField(
                server, { server = it; password = ""; reveal = false }, "Server address", placeholder = "fit.example.com",
                enabled = !state.busy, keyboard = KeyboardType.Uri, imeAction = ImeAction.Next,
                onIme = { focus.moveFocus(FocusDirection.Down) },
                isError = server.isNotBlank() && address == null,
                supporting = when {
                    server.isNotBlank() && address == null -> "Enter an HTTPS address such as https://fit.example.com"
                    else -> null
                },
            )
            SyncField(
                username, { username = it }, "Username", enabled = !state.busy, autofill = ContentType.Username,
                imeAction = ImeAction.Next, onIme = { focus.moveFocus(FocusDirection.Down) },
            )
            SyncField(
                password, { password = it }, "Password", enabled = !state.busy, autofill = ContentType.Password,
                keyboard = KeyboardType.Password, imeAction = ImeAction.Done, onIme = ::submit,
                transformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    IconButton({ reveal = !reveal }) {
                        Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            if (reveal) "Hide password" else "Show password")
                    }
                },
            )
        }
    }
    ErrorNotice(state.error)
    Text("This server can read synced workouts and notes. New workouts sync automatically. We’ll ask before uploading older ones.",
        style = MaterialTheme.typography.bodyMedium, color = OF.muted)
    BusyAction("Sign in", "Signing in…", state.busy, ready, ::submit)
    if (!welcome) Panel {
        Fact(Icons.Rounded.Lock, "Your password is sent to this server only and is not stored on this device.", last = true)
    }
}
