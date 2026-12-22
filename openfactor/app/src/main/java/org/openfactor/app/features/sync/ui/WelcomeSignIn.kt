package org.openfactor.app

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val WELCOME = "sync-welcome"
private const val DECIDED = "decided"

/** Evaluate once on the storage worker. Never displace a workout, restore, or unfinished setup. */
internal fun Context.offerSignIn(data: AppData): Boolean {
    if (data.active != null || data.pastWorkoutEdit != null || data.workoutDraft != null ||
        data.programDraft != null || (!data.onboarding.deferred && data.onboarding.profileDraft != null) || SyncVault.exists(this)) return false
    if (!data.onboarding.completed && !data.onboarding.deferred) return data.history.isEmpty()
    if (getSharedPreferences(WELCOME, Context.MODE_PRIVATE).getBoolean(DECIDED, false)) return false
    // Existing installations upgrading from a version without this choice get one invitation too.
    @Suppress("DEPRECATION")
    val install = packageManager.getPackageInfo(packageName, 0)
    return install.lastUpdateTime > install.firstInstallTime
}

@Composable
internal fun WelcomeSignIn(sync: SyncActions, poster: PosterPlanes, returning: Boolean, onContinue: () -> Unit) {
    val context = LocalContext.current
    val state by sync.state.collectAsState()
    val preview = state.preview
    // Someone who already trains here has no need of an introduction.
    var signingIn by rememberSaveable { mutableStateOf(returning) }
    fun complete() {
        context.getSharedPreferences(WELCOME, Context.MODE_PRIVATE).edit().putBoolean(DECIDED, true).apply()
        onContinue()
    }
    LaunchedEffect(state.connected, state.busy, state.error) {
        if (state.connected && !state.busy && state.error == null) complete()
    }
    BackHandler(enabled = signingIn && !returning && preview == null && !state.busy) { signingIn = false }
    BackHandler(enabled = preview != null && !state.busy) { sync.cancelPreview() }
    if (!signingIn && !state.connected && preview == null) {
        WelcomePoster(poster, ::complete) { signingIn = true }
        return
    }
    Surface(Modifier.fillMaxSize(), color = OF.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(
            Modifier.safeDrawingPadding().imePadding().wrapContentSize(Alignment.Center)
                .widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(24.dp))
                Text("Open Factor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            when {
                state.connected -> {
                    StatusHeader(state.health, if (state.busy) "Syncing your workouts…" else state.headline(), syncServerName(state.server))
                    ErrorNotice(state.error)
                    if (!state.busy && state.error != null) BusyAction("Retry", "Syncing…", false, true, sync::syncNow)
                    TextButton(::complete, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Continue to app") }
                }
                preview != null -> Review(state, preview, sync)
                else -> {
                    Text("Sign in to sync", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                    SignIn(state, sync, welcome = true)
                    TextButton(::complete, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy) {
                        Text("Continue offline", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("You can sign in later in Settings → Server & sync.",
                        color = OF.muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
