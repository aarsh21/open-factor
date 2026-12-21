package org.openfactor.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** The Settings entry carries live state, so the screen behind it is never a surprise. */
@Composable
internal fun SyncSettingsRow(sync: SyncActions, onClick: () -> Unit) {
    val state by sync.state.collectAsState()
    SettingsRow(
        Icons.Rounded.Dns,
        "Server & sync",
        if (state.connected) "${syncServerName(state.server)} · ${state.headline()}" else "Not connected",
        busy = state.connected && state.busy,
        onClick = onClick,
    )
}

private enum class SyncStage { SIGN_IN, PREVIEW, CONNECTED }

@Composable
internal fun ServerSyncScreen(sync: SyncActions, clock24Hour: Boolean, onClose: () -> Unit) {
    val state by sync.state.collectAsState()
    val stage = when {
        state.preview != null -> SyncStage.PREVIEW
        state.connected -> SyncStage.CONNECTED
        else -> SyncStage.SIGN_IN
    }
    // The outgoing review step keeps its numbers while it fades, after the state has moved on.
    var preview by remember { mutableStateOf(state.preview) }
    state.preview?.let { preview = it }
    val motion = LocalAppMotionEnabled.current
    BackHandler { if (stage == SyncStage.PREVIEW) sync.cancelPreview() else onClose() }
    LaunchedEffect(stage) { if (stage == SyncStage.CONNECTED) sync.refreshDevices() }
    Column(Modifier.fillMaxSize().background(OF.background).imePadding()) {
        PageHeading("Server & sync", { if (stage == SyncStage.PREVIEW) sync.cancelPreview() else onClose() })
        AnimatedContent(
            stage,
            Modifier.fillMaxSize(),
            transitionSpec = {
                if (!motion) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn(tween(AppMotion.Step, easing = AppMotion.EaseOut)) +
                    slideInVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) { it / 40 })
                    .togetherWith(fadeOut(tween(AppMotion.Quick)))
            },
            label = "sync stage",
        ) { shown ->
            Column(
                // Keep actions outside the floating navigation's hit area even after bringIntoView.
                Modifier.fillMaxSize().padding(bottom = 112.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp).padding(top = 20.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (shown) {
                    SyncStage.SIGN_IN -> SignIn(state, sync)
                    SyncStage.PREVIEW -> Review(state, preview ?: SyncPreview(0, 0), sync)
                    SyncStage.CONNECTED -> Connected(state, sync, clock24Hour)
                }
            }
        }
    }
}
