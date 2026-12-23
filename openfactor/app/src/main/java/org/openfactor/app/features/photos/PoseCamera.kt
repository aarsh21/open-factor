package org.openfactor.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The phone's own camera, opened for one pose at a time. */
@Stable
internal class PoseCamera(private val busyNow: () -> Boolean, private val open: (PhotoPosition) -> Unit, private val drop: () -> Unit) {
    /** The camera is open, or its picture is being copied. */
    val busy: Boolean get() = busyNow()
    fun take(position: PhotoPosition) { if (!busy) open(position) }
    fun discard() = drop()
}

/**
 * Leaving the camera without a picture leaves nothing behind. A picture goes to [onTaken] once it is in private storage;
 * until that returns true the camera's own file is kept, so a restart or a failed save never loses it. [onStuck] is asked
 * when the picture could not be copied, such as on a full phone: true tries again, false lets it go.
 */
@Composable
internal fun rememberPoseCamera(store: ProgressPhotoStore, onError: (String) -> Unit, onStuck: suspend (String) -> Boolean, onTaken: suspend (PhotoPosition, String) -> Boolean): PoseCamera {
    var pose by rememberSaveable { mutableIntStateOf(0) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var ready by rememberSaveable { mutableStateOf(false) }
    val failed by rememberUpdatedState(onError)
    val stuck by rememberUpdatedState(onStuck)
    val taken by rememberUpdatedState(onTaken)
    val context = LocalContext.current
    fun discard() {
        pending?.let(store::discardCapture)
        pending = null
        ready = false
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        if (pending != null) { if (captured) ready = true else discard() }
    }
    LaunchedEffect(pending, ready) {
        val name = pending ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        var settled = false
        while (!settled) settled = try {
            taken(PhotoPosition.entries[pose], withContext(Dispatchers.IO) { store.importCapture(name) })
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: IOException) {
            !stuck("The photo isn’t saved. Free up storage and try again.")
        } catch (failure: Exception) {
            // Not a picture at all: another try would end the same way.
            failed(failure.message ?: "Could not save camera photo. Take it again or choose one from your library.")
            true
        }
        discard()
    }
    fun open() {
        runCatching {
            val name = store.createCapture()
            ready = false
            pending = name
            camera.launch(store.captureUri(name))
        }.onFailure {
            discard()
            failed("No camera is available. Choose a photo from your library.")
        }
    }
    // The scanner declares the camera permission, and Android then asks for it here too.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) open() else failed("The camera isn’t allowed. Choose a photo from your library, or allow it in your phone’s settings.")
    }
    return remember(store, context) {
        PoseCamera({ pending != null }, { position ->
            pose = position.ordinal
            if (context.cameraAllowed()) open() else permission.launch(Manifest.permission.CAMERA)
        }, ::discard)
    }
}
