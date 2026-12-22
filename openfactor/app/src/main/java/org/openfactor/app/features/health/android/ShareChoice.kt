package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.IOException
import kotlinx.coroutines.launch

/** One thing that may be shared. It is off until someone chooses it here and Android allows it, and it asks for nothing else. */
internal class ShareChoice(
    val status: ShareStatus,
    /** Android said no the last time it was asked. */
    val refused: Boolean,
    /** The choice itself could not be kept on this phone. */
    val unsaved: Boolean,
    val choose: (Boolean) -> Unit,
    /** Asks Android again, or opens its settings once it no longer shows the question. */
    val allow: () -> Unit,
) {
    val on get() = status.ledger.enabled && status.problem != ShareProblem.ACCESS_OFF
}

@Composable
internal fun <L> rememberShareChoice(sharer: HealthSharer<L, *>, log: L): ShareChoice {
    val context = LocalContext.current
    val status by sharer.status.collectAsState()
    val latestLog by rememberUpdatedState(log)
    val scope = rememberCoroutineScope()
    var refusals by rememberSaveable { mutableIntStateOf(0) }
    var inSettings by rememberSaveable { mutableStateOf(false) }
    var unsaved by remember { mutableStateOf(false) }
    fun keep(change: suspend () -> Unit) {
        scope.launch {
            unsaved = try { change(); false } catch (_: IOException) { true }
        }
    }
    fun turnOn() {
        refusals = 0
        keep { if (sharer.status.value.ledger.enabled) sharer.sync(latestLog) else sharer.turnOn(latestLog) }
    }
    val permission = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (granted.containsAll(sharer.action.permissions)) turnOn() else refusals++
    }
    fun ask() {
        try { permission.launch(sharer.action.permissions) } catch (_: Exception) { refusals++ }
    }
    // Allowed in Android's settings after being sent there from here: that is the same yes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (inSettings) { inSettings = false; scope.launch { if (sharer.allowed()) turnOn() } }
    }
    return ShareChoice(
        status, refusals > 0, unsaved,
        choose = { on -> if (on) ask() else keep { refusals = 0; sharer.turnOff() } },
        allow = { if (refusals < 2) ask() else inSettings = context.openHealthConnectAccess() },
    )
}
