package org.openfactor.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** What the page says once a number is known; null keeps looking. */
internal class ScanAnswer(val title: String, val detail: String, val action: String, val onAction: () -> Unit)

/**
 * The camera, edge to edge, with one window to hold a pack in. A number can always be typed instead, so nobody
 * without a camera, or without the wish to allow it, is stuck here.
 */
@Composable
internal fun BarcodeScanner(code: String?, answer: ScanAnswer?, onCode: (String) -> Unit, onAgain: () -> Unit, plate: PlateReader? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val feel = LocalFeel.current
    var allowed by remember { mutableStateOf(context.cameraAllowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    LaunchedEffect(Unit) { if (!allowed && !asked) ask.launch(Manifest.permission.CAMERA) }
    // Back from the phone's settings with the answer changed.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allowed = context.cameraAllowed(); onPauseOrDispose { } }
    fun found(digits: String) { if (code == null) { feel.play(Touch.FOUND); onCode(digits) } }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DarkBars()
        var torch by remember { mutableStateOf(false) }
        var hasTorch by remember { mutableStateOf(false) }
        val live = allowed && !broken
        val shutter = if (plate == null) null else rememberShutter()
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("Barcode scanner")) {
            if (live) {
                BarcodeCamera(torch, { hasTorch = it }, { broken = true }, { if (!typing && shutter?.pressed != true) found(it) }, Modifier.fillMaxSize(), shutter)
                // A plate needs the whole picture. The window then only closes in on a code that was found.
                if (plate == null || code != null) ScanWindow(code != null, Modifier.fillMaxSize())
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClose) { Icon(Icons.Rounded.Close, "Close scanner", tint = Color.White) }
                if (live && hasTorch) IconButton({ torch = !torch }) {
                    Icon(if (torch) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, if (torch) "Turn light off" else "Turn light on", tint = Color.White)
                }
            }
            val panel = answer != null || typing
            if (!panel) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (live && plate == null) ScanHint()
                else if (!live) CameraNeeded(broken, refused = asked && !allowed, plate) {
                    val again = (context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ?: true
                    if (!asked || again) ask.launch(Manifest.permission.CAMERA)
                    else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }
                if (plate == null || shutter == null) TextButton({ typing = true }) { Text("Type the number", color = Color.White) }
                else PlateControls(plate, shutter.takeIf { live && code == null }) { typing = true }
            }
            val motion = LocalAppMotionEnabled.current
            AnimatedVisibility(panel, Modifier.align(Alignment.BottomCenter),
                enter = if (motion) slideInVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) { it } else EnterTransition.None, exit = ExitTransition.None, label = "scan answer") {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(OF.background)
                    .navigationBarsPadding().imePadding().padding(horizontal = 18.dp).padding(top = 22.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (answer != null && code != null) FoundPanel(code, answer) { typing = false; onAgain() }
                    else TypePanel({ typing = false }) { typing = false; found(it) }
                }
            }
        }
    }
}

/** Everything but the window is dimmed. When a code is read the frame closes in on it and takes the food colour. */
@Composable
private fun ScanWindow(found: Boolean, modifier: Modifier) {
    val motion = LocalAppMotionEnabled.current
    val hold by animateFloatAsState(if (found) 1f else 0f, if (motion) spring(.7f, 600f) else snap(), label = "scan window")
    val lit = OF.food
    val cutOut = remember { Path().apply { fillType = PathFillType.EvenOdd } }
    Canvas(modifier.semantics { contentDescription = "Camera picture. Hold the barcode in the middle." }) {
        val width = minOf(size.width * .8f, 420.dp.toPx()) * (1f - .06f * hold)
        val height = width * .56f
        val corner = 22.dp.toPx()
        val window = Rect(Offset((size.width - width) / 2, (size.height - height) / 2), Size(width, height))
        cutOut.rewind(); cutOut.fillType = PathFillType.EvenOdd
        cutOut.addRect(Rect(Offset.Zero, size))
        cutOut.addRoundRect(RoundRect(window, CornerRadius(corner)))
        drawPath(cutOut, Color.Black.copy(alpha = .6f))
        drawRoundRect(lerp(Color.White, lit, hold.coerceIn(0f, 1f)), window.topLeft, window.size, CornerRadius(corner), style = Stroke((2f + 1.5f * hold).dp.toPx()))
    }
}

@Composable
private fun ScanHint() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(7_000); slow = true }
    Text(if (slow) "Hold the pack flat, about a hand’s length away" else "Hold the barcode in the window",
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun ColumnScope.CameraNeeded(broken: Boolean, refused: Boolean, plate: PlateReader?, onAllow: () -> Unit) {
    Text(if (broken) "The camera isn’t available" else if (plate == null) "Scan with the camera" else "Photograph a meal", Modifier.semantics { heading() }, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
    Text(if (broken) (if (plate == null) "Another app may be using it. You can still type the number under the bars." else "Another app may be using it.")
        else if (plate == null) "The picture is read on this phone. It is never saved or sent." else "The photo goes to ${plate.reader}. Barcodes are read on this phone.",
        Modifier.padding(bottom = 10.dp), color = Color.White.copy(alpha = .72f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    if (!broken) Button(onAllow, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = OF.action,
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(if (refused) "Allow the camera" else "Continue") }
}

@Composable
private fun FoundPanel(code: String, answer: ScanAnswer, onAgain: () -> Unit) {
    Text(answer.title, Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
    Text(Barcode.spaced(code), color = OF.foodMark, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    Text(answer.detail, Modifier.padding(bottom = 10.dp), color = OF.muted, style = MaterialTheme.typography.bodyMedium)
    PrimaryAction(answer.action, answer.onAction)
    TextButton(onAgain, Modifier.fillMaxWidth()) { Text("Scan again", color = OF.muted) }
}

@Composable
private fun TypePanel(onCancel: () -> Unit, onFind: (String) -> Unit) {
    var text by rememberSavedText { "" }
    var tried by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val digits = Barcode.digits(text)
    val wrong = tried && digits?.let(Barcode::isValid) != true
    fun find() { tried = true; if (digits != null && Barcode.isValid(digits)) onFind(digits) }
    Text("Type the number", Modifier.padding(bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    InputField(text, { text = it.filter { char -> char.isDigit() || char == ' ' }.take(18); tried = false }, Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text("Barcode") }, singleLine = true, isError = wrong,
        supportingText = { Text(if (!wrong) "Every digit under the bars, the small first and last ones too" else if (digits == null) "A barcode has 8 to 14 digits" else "One digit looks wrong. Check it against the pack") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search), keyboardActions = KeyboardActions { find() })
    PrimaryAction("Find food", ::find, Modifier.padding(top = 8.dp))
    TextButton(onCancel, Modifier.fillMaxWidth()) { Text("Back", color = OF.muted) }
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
