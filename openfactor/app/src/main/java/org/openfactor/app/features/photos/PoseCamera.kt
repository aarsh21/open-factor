package org.openfactor.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
 * until that returns true the camera's own file is kept, so a restart or a failed save never loses it. When it could not
 * be saved, such as on a full phone, the person says whether to try again; nothing else on the page can answer for them.
 */
@Composable
internal fun rememberPoseCamera(store: ProgressPhotoStore, onError: (String) -> Unit, onTaken: suspend (PhotoPosition, String) -> Boolean): PoseCamera {
    var capture by rememberSaveable { mutableStateOf<PoseCapture>(PoseCapture.Idle) }
    val failed by rememberUpdatedState(onError)
    val taken by rememberUpdatedState(onTaken)
    val context = LocalContext.current
    fun discard() {
        (capture as? PoseCapture.File)?.let { store.discardCapture(it.name) }
        capture = PoseCapture.Idle
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val file = capture as? PoseCapture.File
        if (file?.step == CaptureStep.CAMERA) {
            if (captured) capture = file.copy(step = CaptureStep.SAVING) else discard()
        }
    }
    LaunchedEffect(capture) {
        val file = capture as? PoseCapture.File ?: return@LaunchedEffect
        if (file.step != CaptureStep.SAVING) return@LaunchedEffect
        val saved = try {
            val reference = withContext(Dispatchers.IO) { store.importCapture(file.name) }
            if (capture != file) return@LaunchedEffect
            taken(file.pose, reference)
        } catch (_: IOException) {
            false
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            // Not a picture at all: another try would end the same way.
            failed(failure.message ?: "Could not save camera photo. Take it again or choose one from your library.")
            true
        }
        if (capture == file) {
            if (saved) discard() else capture = file.copy(step = CaptureStep.RETRY)
        }
    }
    fun open(pose: PhotoPosition) {
        runCatching {
            val name = store.createCapture()
            capture = PoseCapture.File(pose, name, CaptureStep.CAMERA)
            camera.launch(store.captureUri(name))
        }.onFailure {
            discard()
            failed("No camera is available. Choose a photo from your library.")
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        (capture as? PoseCapture.Permission)?.let {
            if (granted) open(it.pose) else {
                discard()
                failed("The camera isn’t allowed. Choose a photo from your library, or allow it in your phone’s settings.")
            }
        }
    }
    (capture as? PoseCapture.File)?.takeIf { it.step == CaptureStep.RETRY }?.let { file ->
        UnsavedPhotoDialog({ capture = file.copy(step = CaptureStep.SAVING) }, ::discard)
    }
    return remember(store, context) {
        PoseCamera({ capture != PoseCapture.Idle }, { position ->
            if (context.cameraAllowed()) open(position) else {
                capture = PoseCapture.Permission(position)
                runCatching { permission.launch(Manifest.permission.CAMERA) }.onFailure {
                    discard()
                    failed("The camera isn’t available.")
                }
            }
        }, ::discard)
    }
}

private enum class CaptureStep { CAMERA, SAVING, RETRY }
private sealed interface PoseCapture : java.io.Serializable {
    data object Idle : PoseCapture
    data class Permission(val pose: PhotoPosition) : PoseCapture
    data class File(val pose: PhotoPosition, val name: String, val step: CaptureStep) : PoseCapture
}
