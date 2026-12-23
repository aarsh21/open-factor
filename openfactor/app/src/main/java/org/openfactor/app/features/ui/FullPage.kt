package org.openfactor.app

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/** A whole page over whatever was open, for something that can be asked for from more than one place. */
@Composable
internal fun FullPage(onClose: () -> Unit, /** False where the page draws to the edges itself. */ inset: Boolean = true, content: @Composable () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val page = OF.background
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { window ->
            SideEffect {
                window.setDimAmount(0f)
                // The page's own colour runs under the navigation buttons, as it does everywhere else.
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                @Suppress("DEPRECATION") window.navigationBarColor = android.graphics.Color.TRANSPARENT
                val light = page.luminance() > .5f
                WindowCompat.getInsetsController(window, window.decorView).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().background(page).then(if (inset) Modifier.systemBarsPadding() else Modifier)) { content() }
        }
    }
