package org.openfactor.app

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * The live picture. Frames are read in memory and dropped; nothing is stored or sent. With a [shutter] it can also take
 * the one photo that is asked for, cut to what the screen showed.
 */
@Composable
internal fun BarcodeCamera(
    torch: Boolean, onReady: (hasTorch: Boolean) -> Unit, onUnavailable: () -> Unit, onCode: ((String) -> Unit)?, modifier: Modifier = Modifier, shutter: Shutter? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val code by rememberUpdatedState(onCode)
    val ready by rememberUpdatedState(onReady)
    val unavailable by rememberUpdatedState(onUnavailable)
    // A texture, not a surface: it sits under the dimmed edge and moves with the page on every phone.
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val scope = rememberCoroutineScope()
    val analyzing = onCode != null
    val aspect = remember { java.util.concurrent.atomic.AtomicReference(1f) }
    var camera by remember(owner, shutter, analyzing) { mutableStateOf<Camera?>(null) }
    // The first picture fades up out of the black instead of snapping on.
    val streaming by produceState(false, view) {
        val observer = Observer<PreviewView.StreamState> { state -> if (state == PreviewView.StreamState.STREAMING) value = true }
        view.previewStreamState.observe(owner, observer)
        awaitDispose { view.previewStreamState.removeObserver(observer) }
    }
    val shown by animateFloatAsState(if (streaming) 1f else 0f, if (LocalAppMotionEnabled.current) tween(AppMotion.Enter) else snap(), label = "camera")
    AndroidView({ view }, modifier.onSizeChanged {
        aspect.set(it.width.toFloat() / it.height.coerceAtLeast(1))
    }.graphicsLayer { alpha = shown })
    // The picture stands still the moment the shutter is pressed, while the camera is still busy with it.
    val still = shutter?.takeIf { it.pressed }?.let { remember { view.bitmap?.asImageBitmap() } }
    if (still != null) Image(still, null, modifier, contentScale = ContentScale.Crop)
    DisposableEffect(owner, shutter, analyzing) {
        val worker = Executors.newSingleThreadExecutor()
        var release: (() -> Unit)? = null
        // Both the provider continuation and every PreviewView access belong to the UI thread.
        val bind = scope.launch(Dispatchers.Main) {
            try {
                val cameras = ProcessCameraProvider.awaitInstance(context)
                val shape = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                val preview = Preview.Builder().setResolutionSelector(shape.build()).build().apply { surfaceProvider = view.surfaceProvider }
                val main = ContextCompat.getMainExecutor(context)
                val analysis = if (!analyzing) null else ImageAnalysis.Builder()
                    .setResolutionSelector(shape.setResolutionStrategy(
                        ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis?.setAnalyzer(worker, BarcodeAnalyzer(aspect::get) { found ->
                    main.execute { if (release != null) code?.invoke(found) }
                })
                val lens = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                val uses = listOfNotNull(preview, analysis, shutter?.use)
                val seen = if (shutter == null) null else view.awaitViewPort()
                val group = UseCaseGroup.Builder().apply { uses.forEach(::addUseCase); seen?.let(::setViewPort) }.build()
                val bound = cameras.bindToLifecycle(owner, lens, group)
                release = {
                    analysis?.clearAnalyzer()
                    cameras.unbind(*uses.toTypedArray())
                }
                camera = bound
                ready(bound.cameraInfo.hasFlashUnit())
                shutter?.bound()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("OpenFactorFood", "The camera did not open", error)
                unavailable()
            }
        }
        onDispose {
            bind.cancel()
            val unbind = release
            release = null
            unbind?.invoke()
            worker.shutdown()
            shutter?.unbound()
        }
    }
    LaunchedEffect(camera, torch) { camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch) }
}

/** Known once the preview has been laid out. */
private suspend fun PreviewView.awaitViewPort(): ViewPort? { repeat(20) { viewPort?.let { found -> return found }; delay(16) }; return viewPort }

private class BarcodeAnalyzer(private val screen: () -> Float, private val onCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val decoder = BarcodeDecoder()
    private val votes = ScanVotes()
    private var pixels = ByteArray(0)
    private var sideways = false

    override fun analyze(image: ImageProxy) = image.use {
        val plane = it.planes[0]
        val buffer = plane.buffer
        val size = buffer.remaining()
        if (pixels.size < size) pixels = ByteArray(size)
        buffer.get(pixels, 0, size)
        val frame = GreyFrame(pixels, plane.rowStride, it.width, it.height, it.imageInfo.rotationDegrees)
        val picture = if (frame.rotation % 180 == 0) it.width.toFloat() / it.height else it.height.toFloat() / it.width
        val found = decoder.read(frame, sideways, (screen() / picture).coerceIn(.2f, 1f))
        // Stay with the direction that works; otherwise try the other one next.
        if (found == null) sideways = !sideways
        else if (votes.agreed(found, android.os.SystemClock.elapsedRealtime())) onCode(found)
    }
}
