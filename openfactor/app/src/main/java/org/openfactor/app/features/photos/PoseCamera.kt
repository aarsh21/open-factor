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
import kotlinx.coroutines.CompletableDeferred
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
 * until that returns true the camera's own file is kept, so a restart or a failed save never loses it. When it could not
 * be saved, such as on a full phone, the person says whether to try again; nothing else on the page can answer for them.
 */
@Composable
internal fun rememberPoseCamera(store: ProgressPhotoStore, onError: (String) -> Unit, onTaken: suspend (PhotoPosition, String) -> Boolean): PoseCamera {
    var pose by rememberSaveable { mutableIntStateOf(0) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var ready by rememberSaveable { mutableStateOf(false) }
    val failed by rememberUpdatedState(onError)
    val taken by rememberUpdatedState(onTaken)
    var question by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val context = LocalContext.current
    fun discard() {
        pending?.let(store::discardCapture)
        pending = null
        ready = false
    }
    suspend fun tryAgain(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        question = answer
        return try { answer.await() } finally { question = null }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        if (pending != null) { if (captured) ready = true else discard() }
    }
    LaunchedEffect(pending, ready) {
        val name = pending ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        suspend fun saved(): Boolean = try {
            taken(PhotoPosition.entries[pose], withContext(Dispatchers.IO) { store.importCapture(name) })
        } catch (_: IOException) {
            false
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // Not a picture at all: another try would end the same way.
            failed(failure.message ?: "Could not save camera photo. Take it again or choose one from your library.")
            true
        }
        while (!saved()) if (!tryAgain()) break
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
    question?.let { answer -> UnsavedPhotoDialog({ answer.complete(true) }) { answer.complete(false) } }
    return remember(store, context) {
        PoseCamera({ pending != null }, { position ->
            pose = position.ordinal
            if (context.cameraAllowed()) open() else permission.launch(Manifest.permission.CAMERA)
        }, ::discard)
    }
}
