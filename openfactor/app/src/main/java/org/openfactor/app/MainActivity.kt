package org.openfactor.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private var workoutOpenRequest by mutableIntStateOf(0)
    private var entrance by mutableStateOf(Entrance.WAITING)
    private var composed = false
    private var stillStarting = false

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == WorkoutNotifications.OPEN_WORKOUT) workoutOpenRequest++
    }

    override fun onStart() {
        super.onStart()
        androidx.lifecycle.ViewModelProvider(this)[WorkoutViewModel::class.java].syncForeground()
    }

    override fun onResume() {
        super.onResume()
        androidx.lifecycle.ViewModelProvider(this)[WorkoutViewModel::class.java].resumeMeals()
    }

    override fun onPause() {
        // Typed set values are saved off the main thread; make them durable before the app can be killed.
        androidx.lifecycle.ViewModelProvider(this)[WorkoutViewModel::class.java].flushPendingSaves()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The stored data starts loading here.
        androidx.lifecycle.ViewModelProvider(this)[WorkoutViewModel::class.java]
        entrance = if (savedInstanceState != null || android.os.Build.VERSION.SDK_INT < 31) Entrance.VISIBLE else Entrance.WAITING
        if (android.os.Build.VERSION.SDK_INT >= 31 && savedInstanceState == null) {
            // Start the welcome after the system's starting surface is gone, not underneath it.
            splashScreen.setOnExitAnimationListener { splash ->
                splash.remove()
                entrance = Entrance.VISIBLE
            }
        }
        holdFirstFrameUntilLoaded()
        // A recreated activity restores its current route. The retained launch intent is not a new tap.
        if (savedInstanceState == null && intent.action == WorkoutNotifications.OPEN_WORKOUT) workoutOpenRequest++
        enableEdgeToEdge(
            statusBarStyle =
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle =
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
            // Android 8 focuses a window's first focusable view even in touch mode, and refocuses it whenever
            // focus is cleared. Compose hands that to the first set field, so the workout keypad opened by itself
            // and Back or an outside tap could never close it. Android 9 dropped both; on 8 the frame absorbs it.
            findViewById<android.view.ViewGroup>(android.R.id.content).apply {
                isFocusableInTouchMode = true
                descendantFocusability = android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
                // Focusable would make it one screen-sized accessibility node; its children stay accessible.
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
        setContent {
            val vm: WorkoutViewModel = viewModel()
            val startup by vm.startup.collectAsState()
            val libraryReady by vm.libraryReady.collectAsState()
            ReportDrawnWhen { startup == StartupPhase.READY && libraryReady }
            // Stored data (and with it the theme) loads off the main thread; nothing reads data before then.
            CompositionLocalProvider(LocalStillStarting provides remember { { stillStarting = it } }) {
                if (startup != StartupPhase.READY) OpenFactorTheme { StartupLoading() }
                else AppWindow(vm)
            }
            SideEffect { composed = true }
        }
    }

    /**
     * Keeps the starting surface (Android 12+) or window background up until there is a real page, so the first frame is
     * the app rather than a placeholder, which would only delay that page by the time it takes to draw. It asks what is
     * composed: the data itself arrives a moment earlier. The hold is capped; a slow load shows [StartupLoading].
     */
    private fun holdFirstFrameUntilLoaded() {
        val content = findViewById<android.view.View>(android.R.id.content)
        val started = android.os.SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if ((!composed || stillStarting) && android.os.SystemClock.uptimeMillis() - started < FIRST_FRAME_HOLD_MS) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                // The exit-animation callback is not guaranteed (no starting surface, some launchers and test
                // harnesses); never leave the entrance waiting on it once the app is actually drawing.
                if (entrance == Entrance.WAITING) {
                    entrance = Entrance.DRAWING
                    content.postDelayed({
                        if (entrance == Entrance.DRAWING && !isDestroyed) entrance = Entrance.VISIBLE
                    }, REVEAL_FALLBACK_MS)
                }
                return true
            }
        })
    }

    @Composable
    private fun AppWindow(vm: WorkoutViewModel) {
        val data by vm.data.collectAsState()
        // The window root needs only the theme; set-row edits must not recompose it.
        val theme by remember { derivedStateOf { data.preferences.theme } }
        val palette by remember { derivedStateOf { data.preferences.palette } }
        val vibration by remember { derivedStateOf { data.preferences.vibration } }
        OpenFactorTheme(theme, palette, vibration) {
            // Bar icons follow the palette's actual tone, mid cross-fade included, so neither they nor
            // the window behind the app keep charcoal under another palette.
            val dark = OF.palette.isDark
            // Only a settled tone replaces the window drawable, not every frame of the cross-fade.
            LaunchedEffect(palette, dark) { window.setBackgroundDrawable(palette.colors(dark).background.toArgb().toDrawable()) }
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            CompositionLocalProvider(LocalAppWindowRevealed provides (entrance == Entrance.VISIBLE)) {
                OpenFactorApp(vm, workoutOpenRequest)
            }
        }
    }

    private companion object {
        const val FIRST_FRAME_HOLD_MS = 1_500L
        const val REVEAL_FALLBACK_MS = 1_000L
    }
}

@Composable
private fun StartupLoading() {
    StillStarting()
    Surface(Modifier.fillMaxSize(), color = OF.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Open Factor", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator()
        }
    }
}

@Composable
fun OpenFactorApp(vm: WorkoutViewModel = viewModel(), workoutOpenRequest: Int = 0) {
    val startup by vm.startup.collectAsState()
    if (startup == StartupPhase.READY) LoadedOpenFactorApp(vm, workoutOpenRequest) else StartupLoading()
}

private enum class Entrance { WAITING, DRAWING, VISIBLE }
