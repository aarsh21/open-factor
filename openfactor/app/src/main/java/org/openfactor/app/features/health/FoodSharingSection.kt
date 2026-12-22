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

/** Follows the log while the app is open. A change made just before leaving is picked up on the next visit. */
@Composable
fun FoodSharing(data: Flow<AppData>, latest: () -> AppData) {
    val sharer = foodSharer()
    val status by sharer.status.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(sharer, status.ledger.enabled) {
        if (!status.ledger.enabled) return@LaunchedEffect
        data.map { it.nutrition }.distinctUntilChanged { old, new -> old.entries === new.entries }.conflate().collect {
            // Long enough to undo a slip or finish logging a plate before anything leaves the app.
            delay(1_500)
            sharer.sync(latest().nutrition)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { sharer.sync(latest().nutrition) } }
}

@Composable
private fun foodSharer(): FoodSharer {
    val context = LocalContext.current
    return remember(context) { FoodSharer.of(context) }
}

/** The one place food sharing is turned on or off. Reading and sharing are separate choices with separate access. */
@Composable
fun FoodSharingSection(log: NutritionLog, openAccess: () -> Unit) {
    val sharer = foodSharer()
    val status by sharer.status.collectAsState()
    val latestLog by rememberUpdatedState(log)
    val scope = rememberCoroutineScope()
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (granted.containsAll(HealthConnectAction.SHARE_FOOD.permissions)) {
            refused = false
            scope.launch { if (sharer.status.value.ledger.enabled) sharer.sync(latestLog) else sharer.turnOn(latestLog) }
        } else refused = true
    }
    fun ask() {
        try {
            permission.launch(HealthConnectAction.SHARE_FOOD.permissions)
        } catch (_: Exception) {
            refused = true
        }
    }
    FoodSharingControls(
        status, log.earlierThanShared(status.ledger), refused,
        onShare = { on -> if (on) ask() else scope.launch { refused = false; sharer.turnOff() } },
        onEarlier = { scope.launch { sharer.shareEarlier(latestLog) } },
        onRemove = { scope.launch { sharer.removeAll() } },
        onAllow = { if (refused) openAccess() else ask() },
    )
}

@Composable
internal fun FoodSharingControls(
    status: FoodShareStatus,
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
        Text("Share your food", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        PreferenceSwitch("Share food with Health Connect",
            "Writes each food’s name, meal, calories, protein, carbs, fat and other known nutrients, so health apps you allow can count them.",
            ledger.enabled, onShare)
        when {
            refused || (ledger.enabled && status.problem == FoodShareProblem.ACCESS_OFF) -> {
                Note(if (ledger.enabled) "Sharing is paused because Health Connect doesn’t let Open Factor write nutrition. Your food log here is complete."
                    else "Health Connect needs your permission to accept nutrition from Open Factor. Nothing was shared.")
                TextButton(onAllow) { Text(if (refused) "Open Health Connect access" else "Allow again") }
            }
            ledger.enabled && status.problem != null ->
                Note("Some food isn’t shared yet. Open Factor tries again when you log food or come back. Your food log here is complete.")
            ledger.enabled && shared == 0 -> Note("On. Food you log for today or later will be shared.")
            ledger.enabled -> Note(foodsShared(shared) + (ledger.since?.let { ", from ${it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))} on." } ?: "."))
            shared > 0 -> Note("Sharing is off. ${foodsShared(shared)} earlier and still in Health Connect.")
            else -> Note("Off. When you turn this on, sharing starts with today’s food.")
        }
        if (ledger.enabled && status.problem == null && earlier > 0) TextButton(onEarlier) {
            Text(if (earlier == 1) "Share 1 earlier food too" else "Share $earlier earlier foods too")
        }
        if (!ledger.enabled && shared > 0) {
            if (status.problem != null) Note("They couldn’t be removed. Check Health Connect access and try again.")
            TextButton(onRemove) { Text("Remove them from Health Connect") }
        }
    }
}

private fun foodsShared(count: Int) = if (count == 1) "1 food shared" else "$count foods shared"

@Composable
private fun Note(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onSurfaceVariant)
