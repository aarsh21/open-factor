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
 * until that returns true the camera's own file is kept, so a restart or a failed save never loses it.
 */
@Composable
internal fun rememberPoseCamera(store: ProgressPhotoStore, onError: (String) -> Unit, onTaken: suspend (PhotoPosition, String) -> Boolean): PoseCamera {
    var pose by rememberSaveable { mutableIntStateOf(0) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var ready by rememberSaveable { mutableStateOf(false) }
    val failed by rememberUpdatedState(onError)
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
        try {
            do { val reference = withContext(Dispatchers.IO) { store.importCapture(name) } } while (!taken(PhotoPosition.entries[pose], reference))
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            failed(failure.message ?: "Could not save camera photo. Try again or choose from your library.")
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
