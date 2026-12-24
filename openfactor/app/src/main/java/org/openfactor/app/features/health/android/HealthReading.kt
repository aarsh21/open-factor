package org.openfactor.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why there is nothing new from Health Connect. Whatever was saved before is still here. */
internal enum class ReadingProblem { NOT_ALLOWED, ACCESS_CHANGED, UNAVAILABLE, FAILED, NOT_SAVED, NO_ACCESS_SCREEN, NO_SETTINGS, NO_STORE }

/** The screens Android owns. Each answers whether it could be opened. */
internal class HealthScreens(val ask: (Set<String>) -> Boolean, val settings: () -> Boolean, val store: () -> Boolean)

internal sealed interface ReadingStatus : java.io.Serializable {
    data object Idle : ReadingStatus
    data object Asking : ReadingStatus
    data object Reading : ReadingStatus
    data object Saved : ReadingStatus
    data class Failed(val why: ReadingProblem) : ReadingStatus
}

/** What has to outlive the process while Android's own screens are in front. */
internal class HealthVisit(
    val status: MutableState<ReadingStatus> = mutableStateOf(ReadingStatus.Idle),
    val asked: MutableState<Int> = mutableStateOf(0),
)

/**
 * Reading from Health Connect, the same way in the first run and in Settings: one touch asks Android, reads and saves.
 * Being allowed is not being connected; [HealthConnectSyncState] says that, and only once the readings are saved.
 */
@Stable
internal class HealthReading(
    private val scope: CoroutineScope,
    private val provider: () -> HealthConnectAvailability,
    private val allowed: suspend () -> HealthConnectResult<Set<String>>,
    private val read: suspend () -> HealthConnectResult<HealthConnectSyncData>,
    private val save: (HealthConnectSyncData) -> Unit,
    private val screens: HealthScreens,
    visit: HealthVisit = HealthVisit(),
) {
    var availability by mutableStateOf(provider())
        private set
    /** Null until Android has said what is allowed. */
    var grants by mutableStateOf<Set<String>?>(null)
        private set
    private var status by visit.status
    private var checkId = 0
    init {
        // Only Android's permission request can still be running in a recreated screen.
        if (status == ReadingStatus.Reading || status == ReadingStatus.Saved) status = ReadingStatus.Idle
    }
    val busy get() = status == ReadingStatus.Reading
    val waiting get() = status == ReadingStatus.Asking
    val problem get() = (status as? ReadingStatus.Failed)?.why
    val synced get() = status == ReadingStatus.Saved
    private var asked by visit.asked

    val checking get() = grants == null
    val canRead get() = canSyncHealthConnect(grants.orEmpty())
    val pending get() = busy || waiting || checking

    /** On every return to the app. Access given in Android's settings is as good as access given here. */
    fun resume() {
        val had = availability
        availability = provider()
        if (availability != had && !waiting && !busy) status = ReadingStatus.Idle
        val check = ++checkId
        scope.launch {
            val before = grants
            val now = (allowed() as? HealthConnectResult.Success)?.value.orEmpty()
            if (check != checkId) return@launch
            grants = now
            if (before != null && (now - before).isNotEmpty() && canRead && !busy && !waiting) sync()
        }
    }

    fun connect() {
        if (pending) return
        when {
            availability == HealthConnectAvailability.UPDATE_REQUIRED -> status = if (screens.store()) ReadingStatus.Idle else ReadingStatus.Failed(ReadingProblem.NO_STORE)
            availability != HealthConnectAvailability.AVAILABLE -> Unit
            canRead -> sync()
            else -> ask()
        }
    }

    /** Weight, body fat and steps are one question. Someone who allowed a part of it can be asked for the rest. */
    fun ask() {
        if (pending) return
        status = ReadingStatus.Idle
        if (asked >= 2) return openAccess()
        asked++
        status = ReadingStatus.Asking
        if (!screens.ask(healthConnectReadPermissions)) {
            availability = provider()
            status = ReadingStatus.Failed(ReadingProblem.NO_ACCESS_SCREEN)
        }
    }

    fun answered(granted: Set<String>) {
        if (!waiting) return
        checkId++
        status = ReadingStatus.Idle
        grants = granted.intersect(healthConnectReadPermissions)
        if (canRead) sync() else status = ReadingStatus.Failed(ReadingProblem.NOT_ALLOWED)
    }

    fun openAccess() {
        if (pending) return
        status = if (screens.settings()) ReadingStatus.Idle else ReadingStatus.Failed(ReadingProblem.NO_SETTINGS)
    }

    private fun sync() {
        if (busy || waiting) return
        status = ReadingStatus.Reading
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            try {
                status = when (val result = read()) {
                    is HealthConnectResult.Success -> if (saved(result.value)) ReadingStatus.Saved else ReadingStatus.Failed(ReadingProblem.NOT_SAVED)
                    is HealthConnectResult.PermissionRequired -> { grants = emptySet(); ReadingStatus.Failed(ReadingProblem.NOT_ALLOWED) }
                    is HealthConnectResult.ProviderUnavailable -> {
                        availability = result.availability
                        grants = emptySet()
                        ReadingStatus.Failed(ReadingProblem.UNAVAILABLE)
                    }
                    HealthConnectResult.PermissionRevoked -> { grants = emptySet(); ReadingStatus.Failed(ReadingProblem.ACCESS_CHANGED) }
                    HealthConnectResult.Failed -> ReadingStatus.Failed(ReadingProblem.FAILED)
                }
            } finally {
                if (busy) status = ReadingStatus.Idle
            }
        }
    }

    private fun saved(readings: HealthConnectSyncData): Boolean = try {
        save(readings)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}

@Composable
internal fun rememberHealthReading(save: (HealthConnectSyncData) -> Unit): HealthReading {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestSave by rememberUpdatedState(save)
    val status = rememberSaveable { mutableStateOf<ReadingStatus>(ReadingStatus.Idle) }
    val asked = rememberSaveable { mutableStateOf(0) }
    val answer = remember { mutableStateOf<(Set<String>) -> Unit>({ }) }
    val question = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { answer.value(it) }
    val reading = remember(context) {
        val transfers = HealthConnectTransfers(context.applicationContext)
        HealthReading(
            scope, { healthConnectAvailability(context) },
            allowed = { withContext(Dispatchers.IO) { transfers.grantedReadPermissions() } },
            read = {
                val today = LocalDate.now()
                withContext(Dispatchers.IO) { transfers.sync(today.minusDays(29), today, ZoneId.systemDefault(), context.packageName) }
            },
            save = { latestSave(it) },
            screens = HealthScreens(ask = { opened { question.launch(it) } }, settings = { context.openHealthConnectAccess() }, store = { context.openHealthConnectStore() }),
            visit = HealthVisit(status, asked),
        )
    }
    answer.value = reading::answered
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reading.resume() }
    return reading
}

private inline fun opened(open: () -> Unit): Boolean = try { open(); true } catch (_: Exception) { false }

internal fun Context.openHealthConnectAccess(): Boolean = opened { startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) }

private fun Context.openHealthConnectStore(): Boolean = opened {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding"))
        .setPackage("com.android.vending"))
} || opened {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata")))
}
