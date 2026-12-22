package org.openfactor.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Follows what is saved while the app is open. A change made just before leaving is picked up on the next visit. */
@Composable
fun HealthSharing(data: Flow<AppData>, latest: () -> AppData) {
    val sharers = healthSharers()
    KeepShared(sharers.workouts, data, latest) { it.history }
    KeepShared(sharers.food, data, latest) { it.nutrition }
}

@Composable
private fun <L> KeepShared(sharer: HealthSharer<L, *>, data: Flow<AppData>, latest: () -> AppData, log: (AppData) -> L) {
    val status by sharer.status.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(sharer, status.ledger.enabled) {
        if (!status.ledger.enabled) return@LaunchedEffect
        data.map(log).distinctUntilChanged { old, new -> old === new }.conflate().collect {
            // Long enough to undo a slip or finish logging a plate before anything leaves the app.
            delay(1_500)
            sharer.sync(log(latest()))
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { sharer.sync(log(latest())) } }
}

@Composable
private fun healthSharers(): HealthSharers {
    val context = LocalContext.current
    return remember(context) { HealthSharers.of(context) }
}

/** The one place sharing is turned on or off. Reading, workouts and food are separate choices with separate access. */
@Composable
fun SharingSection(data: AppData, openAccess: () -> Unit) {
    val sharers = healthSharers()
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("Share with Health Connect", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        SharingChoice(sharers.workouts, data.history, WorkoutWords, openAccess)
        if (data.preferences.foodTracking) SharingChoice(sharers.food, data.nutrition, FoodWords, openAccess)
    }
}

@Composable
private fun <L> SharingChoice(sharer: HealthSharer<L, *>, log: L, words: SharingWords, openAccess: () -> Unit) {
    val status by sharer.status.collectAsState()
    val latestLog by rememberUpdatedState(log)
    val scope = rememberCoroutineScope()
    val earlier = remember(log, status.ledger) { sharer.earlier(log) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (granted.containsAll(sharer.action.permissions)) {
            refused = false
            scope.launch { if (sharer.status.value.ledger.enabled) sharer.sync(latestLog) else sharer.turnOn(latestLog) }
        } else refused = true
    }
    fun ask() {
        try {
            permission.launch(sharer.action.permissions)
        } catch (_: Exception) {
            refused = true
        }
    }
    SharingControls(
        words, status, earlier, refused,
        onShare = { on -> if (on) ask() else scope.launch { refused = false; sharer.turnOff() } },
        onEarlier = { scope.launch { sharer.shareEarlier(latestLog) } },
        onRemove = { scope.launch { sharer.removeAll() } },
        onAllow = { if (refused) openAccess() else ask() },
    )
}

/** Everything the two choices say differently. */
internal class SharingWords(
    val title: String,
    val detail: String,
    val one: String,
    val many: String,
    /** What Android calls the access. */
    val access: String,
    val starts: String,
    val next: String,
    val retries: String,
    val safe: String,
) {
    fun count(count: Int) = if (count == 1) "1 $one" else "$count $many"
}

internal val WorkoutWords = SharingWords(
    title = "Share workouts",
    detail = "Writes each finished workout’s name, start time and length. Sets, weights and notes stay here, and calories burned are never guessed.",
    one = "workout", many = "workouts", access = "exercise",
    starts = "sharing starts with today’s workouts", next = "Your next finished workout will be shared.",
    retries = "when you finish a workout or come back", safe = "Your workouts here are complete.",
)

internal val FoodWords = SharingWords(
    title = "Share food",
    detail = "Writes each food’s name, meal, calories, protein, carbs, fat and other known nutrients.",
    one = "food", many = "foods", access = "nutrition",
    starts = "sharing starts with today’s food", next = "Food you log for today or later will be shared.",
    retries = "when you log food or come back", safe = "Your food log here is complete.",
)

@Composable
internal fun SharingControls(
    words: SharingWords,
    status: ShareStatus,
    earlier: Int,
    refused: Boolean,
    onShare: (Boolean) -> Unit,
    onEarlier: () -> Unit,
    onRemove: () -> Unit,
    onAllow: () -> Unit,
) {
    val ledger = status.ledger
    val shared = ledger.shared.size
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PreferenceSwitch(words.title, words.detail, ledger.enabled, onShare)
        when {
            refused || (ledger.enabled && status.problem == ShareProblem.ACCESS_OFF) -> {
                Note(if (ledger.enabled) "Paused. Health Connect doesn’t let Open Factor write ${words.access}. ${words.safe}"
                    else "Health Connect needs your permission to accept ${words.access} from Open Factor. Nothing was shared.")
                TextButton(onAllow) { Text(if (refused) "Open Health Connect access" else "Allow again") }
            }
            ledger.enabled && status.problem != null ->
                Note("Not everything is shared yet. Open Factor tries again ${words.retries}. ${words.safe}")
            ledger.enabled && shared == 0 -> Note("On. ${words.next}")
            ledger.enabled -> Note("${words.count(shared)} shared" + (ledger.since?.let { ", from ${it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))} on." } ?: "."))
            shared > 0 -> Note("Off. ${words.count(shared)} shared earlier and still in Health Connect.")
            else -> Note("Off. When you turn this on, ${words.starts}.")
        }
        if (ledger.enabled && status.problem == null && earlier > 0)
            TextButton(onEarlier) { Text("Share $earlier earlier ${if (earlier == 1) words.one else words.many} too") }
        if (!ledger.enabled && shared > 0) {
            if (status.problem != null) Note("They couldn’t be removed. Check Health Connect access and try again.")
            TextButton(onRemove) { Text("Remove them from Health Connect") }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onSurfaceVariant)
