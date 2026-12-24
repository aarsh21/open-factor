package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var step by rememberSaveable(stateSaver = consentSaver) { mutableStateOf(ConsentStep.IDLE) }

    fun turnOn() {
        refusals = 0
        step = ConsentStep.SAVING
        scope.launch {
            val result = try {
                if (sharer.status.value.ledger.enabled) sharer.sync(latestLog) else sharer.turnOn(latestLog)
                ConsentStep.IDLE
            } catch (_: IOException) { ConsentStep.UNSAVED }
            if (step == ConsentStep.SAVING) step = result
        }
    }
    fun turnOff() {
        if (step == ConsentStep.STOPPING) return
        refusals = 0
        step = ConsentStep.STOPPING
        // Enqueue behind any in-flight write immediately. Leaving the page must not cancel an opt-out.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            step = try {
                withContext(NonCancellable) { sharer.turnOff() }
                ConsentStep.IDLE
            } catch (_: IOException) { ConsentStep.UNSAVED }
        }
    }
    fun refused() { step = ConsentStep.IDLE; refusals++ }
    val permission = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (step == ConsentStep.ASKING) {
            if (granted.containsAll(sharer.action.permissions)) turnOn() else refused()
        }
    }
    fun checkAccess(openIfMissing: Boolean) {
        step = ConsentStep.CHECKING
        scope.launch {
            val allowed = sharer.allowed()
            if (step != ConsentStep.CHECKING) return@launch
            // Access can change through the separate Manage access button, outside this request.
            when {
                allowed -> turnOn()
                openIfMissing && context.openHealthConnectAccess() -> step = ConsentStep.SETTINGS
                else -> step = ConsentStep.IDLE
            }
        }
    }
    fun ask() {
        if (step != ConsentStep.IDLE && step != ConsentStep.UNSAVED) return
        if (refusals >= 2) {
            checkAccess(openIfMissing = true)
        } else {
            step = ConsentStep.ASKING
            try { permission.launch(sharer.action.permissions) } catch (_: Exception) { refused() }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (step == ConsentStep.SETTINGS) checkAccess(openIfMissing = false)
    }
    return ShareChoice(
        status, refusals > 0, step == ConsentStep.UNSAVED,
        choose = { on -> if (on) ask() else turnOff() },
        allow = ::ask,
    )
}

private enum class ConsentStep { IDLE, ASKING, SETTINGS, CHECKING, SAVING, STOPPING, UNSAVED }

// Restore before ON_RESUME can start a fresh check. A suspended permission check needs to run again.
private val consentSaver = Saver<ConsentStep, ConsentStep>(
    save = { it },
    restore = {
        when (it) {
            ConsentStep.CHECKING -> ConsentStep.SETTINGS
            ConsentStep.SAVING, ConsentStep.STOPPING -> ConsentStep.IDLE
            else -> it
        }
    },
)
