package org.openfactor.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat

/** Whether there is a picture, and the one way to ask for it. */
@Stable
internal class CameraAccess {
    var allowed by mutableStateOf(false)
    var broken by mutableStateOf(false)
    var refused by mutableStateOf(false)
    val live: Boolean get() = allowed && !broken
    var request: () -> Unit = {}
}

@Composable
internal fun rememberCameraAccess(): CameraAccess {
    val context = LocalContext.current
    val access = remember { CameraAccess().apply { allowed = context.cameraAllowed() } }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { access.allowed = it; asked = true }
    LaunchedEffect(Unit) { if (!access.allowed && !asked) ask.launch(Manifest.permission.CAMERA) }
    // Back from the phone's settings with the answer changed.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { access.allowed = context.cameraAllowed(); onPauseOrDispose { } }
    access.refused = asked && !access.allowed
    access.request = {
        val again = (context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ?: true
        if (!asked || again) ask.launch(Manifest.permission.CAMERA)
        else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
    return access
}

/** The live picture edge to edge, with the way out and the light above it. [over] is drawn on the picture, [content] by the thumb. */
@Composable
internal fun CameraPage(
    tag: String, closing: String, access: CameraAccess, onClose: () -> Unit, shutter: Shutter?, onCode: ((String) -> Unit)?,
    over: @Composable () -> Unit = {}, content: @Composable BoxScope.() -> Unit,
) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    DarkBars()
    var torch by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black).testTag(tag)) {
        if (access.live) {
            BarcodeCamera(torch, { hasTorch = it }, { access.broken = true }, onCode, Modifier.fillMaxSize(), shutter)
            over()
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClose) { Icon(Icons.Rounded.Close, closing, tint = Color.White) }
            if (access.live && hasTorch) IconButton({ torch = !torch }) {
                Icon(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "Turn light off" else "Turn light on", tint = Color.White)
            }
        }
        content()
    }
}

/** White words stay readable over a white plate. */
internal fun Modifier.cameraFoot() = fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .4f to Color.Black.copy(alpha = .45f), 1f to Color.Black.copy(alpha = .7f)))
    .navigationBarsPadding().padding(horizontal = 18.dp).padding(top = 40.dp, bottom = 14.dp)

@Composable
internal fun ColumnScope.CameraNeeded(access: CameraAccess, title: String, detail: String, broken: String) {
    Text(if (access.broken) "The camera isn’t available" else title, Modifier.semantics { heading() }, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
    Text(if (access.broken) broken else detail, Modifier.padding(bottom = 10.dp), color = Color.White.copy(alpha = .72f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    if (!access.broken) Button(access.request, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = OF.action,
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(if (access.refused) "Allow the camera" else "Continue") }
}

/** The picture is dark in every theme, so the clock and battery stay white over it. */
@Composable
private fun DarkBars() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        window.setDimAmount(0f)
        window.setWindowAnimations(0)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
    }
}

internal fun android.content.Context.cameraAllowed() = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private tailrec fun android.content.Context.activity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.activity()
    else -> null
}
