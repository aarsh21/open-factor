package org.openfactor.app

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Retained across rotation, never registered with saved state. Clearing the child also cancels its work. */
internal class LarpMode : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    var example by mutableStateOf<WorkoutViewModel?>(null)
        private set

    suspend fun enter(personal: WorkoutViewModel) {
        val app = personal.getApplication<Application>()
        val appearance = personal.data.value.preferences
        val initial = withContext(Dispatchers.Default) {
            personal.foodLibrary.load(app)
            val foods = personal.foodLibrary.state.first { it.library != null || it.settled }.library
            val gym = GymProfile(name = "City gym", equipmentIds = personal.equipmentCatalog.prefill("everything"))
            val sample = larpData(LocalDate.now(), personal.catalog, checkNotNull(foods).foods, gym)
            sample.copy(preferences = sample.preferences.copy(theme = appearance.theme, palette = appearance.palette,
                vibration = appearance.vibration, pounds = appearance.pounds, videoStreaming = appearance.videoStreaming))
        }
        val factory = viewModelFactory { initializer { WorkoutViewModel(app, initial) } }
        example = ViewModelProvider(this, factory)[WorkoutViewModel::class.java]
    }

    fun exit() {
        example = null
        viewModelStore.clear()
    }

    override fun onCleared() = exit()
}

internal val LocalLarpMode = staticCompositionLocalOf<LarpMode?> { null }

@Composable
internal fun LarpSwitch(vm: WorkoutViewModel, snackbar: SnackbarHostState) {
    val mode = LocalLarpMode.current ?: return
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        if (loading) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Loading example data", Modifier.weight(1f))
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        } else PreferenceSwitch("Larp mode", "Temporary example data", vm.isLarp) { on ->
            if (!on) mode.exit() else if (!loading) {
                loading = true
                scope.launch {
                    try { mode.enter(vm) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        loading = false
                        snackbar.showSnackbar("Couldn’t load example data")
                    }
                }
            }
        }
    }
}

/** Keep the difference visible even deep in the logger, where a person might otherwise enter real work. */
@Composable
internal fun LarpNotice() {
    val mode = LocalLarpMode.current ?: return
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Larp mode · Changes aren’t saved", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(mode::exit) { Text("Exit") }
    }
}
