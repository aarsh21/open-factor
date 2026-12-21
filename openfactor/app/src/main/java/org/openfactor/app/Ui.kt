package org.openfactor.app

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest

object OF {
    val background: Color @Composable get() = MaterialTheme.colorScheme.background
    val top: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerLow
    val card: Color @Composable get() = MaterialTheme.colorScheme.surface
    val elevated: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
    val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    /** Every palette role, including the navigation and Settings materials. */
    val palette: PaletteColors @Composable get() = LocalPalette.current
    val line: Color @Composable get() = LocalPalette.current.line
    val complete: Color @Composable get() = LocalPalette.current.complete
    val onComplete: Color @Composable get() = LocalPalette.current.onComplete
    val accent: Color @Composable get() = LocalPalette.current.accent
    // Original names, kept so existing callers follow the palette as well.
    val blue: Color @Composable get() = accent
    val green: Color @Composable get() = complete
    val shape = RoundedCornerShape(16.dp)
}

@Composable
fun OpenFactorTheme(
    theme: AppTheme = AppTheme.DARK,
    palette: AppPalette = AppPalette.CHARCOAL,
    content: @Composable () -> Unit,
) {
    val motionEnabled = rememberAppMotionEnabled()
    val configuration = LocalConfiguration.current
    val dark = when (theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val appConfiguration = remember(configuration, dark) {
        Configuration(configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    }
    val colors = rememberCrossfadedPalette(palette.colors(dark), motionEnabled)
    val colorScheme = remember(colors) { colors.colorScheme() }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = {
            CompositionLocalProvider(LocalConfiguration provides appConfiguration,
                LocalAppMotionEnabled provides motionEnabled, LocalPalette provides colors, content = content)
        },
    )
}

@Composable
fun WorkoutNavigation(
    selected: Int,
    scrollEnergy: () -> Float,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val labels = listOf("Dashboard", "Workout", "Exercises", "Settings")
    val motion = LocalAppMotionEnabled.current
    val colors = OF.palette
    val textMeasurer = rememberTextMeasurer()
    val icons =
        listOf(
            Icons.Rounded.Dashboard,
            Icons.Rounded.FitnessCenter,
            Icons.Rounded.Search,
            Icons.Rounded.AccountCircle,
        )
    // Scroll energy changes every scroll frame. Follow it outside composition and read the drift
    // only in graphicsLayer, so scrolling animates the bar in the draw phase without recomposing.
    val scrollDrift = remember { Animatable(0f) }
    val energy by rememberUpdatedState(scrollEnergy)
    LaunchedEffect(motion) {
        snapshotFlow { if (motion) energy() else 0f }.collectLatest { target ->
            // A critically damped spring keeps its velocity as the target moves every scroll frame.
            if (motion) scrollDrift.animateTo(target, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow))
            else scrollDrift.snapTo(target)
        }
    }
    Box(
        modifier.widthIn(max = 480.dp).fillMaxWidth()
            .padding(horizontal = 12.dp).padding(bottom = 14.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(66.dp).selectableGroup()
        ) {
            val slot = (maxWidth - 8.dp) / 5
            val offset by
                animateDpAsState(
                    4.dp + slot * (if (selected < 2) selected else selected + 1),
                    tween(if (motion) AppMotion.Step else 0, easing = AppMotion.EaseOut),
                    label = "navigation pill",
                )
            // Only the material responds to scroll. The four touch targets stay at their fixed
            // anchor.
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val drift = scrollDrift.value
                        translationY = drift * 2.dp.toPx()
                        scaleX = 1f - kotlin.math.abs(drift) * .008f
                        shadowElevation = (6.dp.toPx() + kotlin.math.abs(drift) * 3.dp.toPx())
                        shape = RoundedCornerShape(50)
                        clip = true
                    }
                    .background(colors.navigation)
                    .border(
                        1.dp,
                        colors.navigationRim,
                        RoundedCornerShape(50),
                    )
            ) {
                Box(
                    // Layout-phase read: the 300ms pill slide does not recompose the bar per frame.
                    Modifier.offset { IntOffset(offset.roundToPx(), 4.dp.roundToPx()) }
                        .width(slot)
                        .height(58.dp)
                        .clip(RoundedCornerShape(50))
                        .background(colors.navigationSelected)
                )
            }
            Row(Modifier.fillMaxSize().padding(4.dp)) {
                labels.forEachIndexed { i, label ->
                    if (i == 2)
                        Box(
                            Modifier.weight(1f).fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val interactions = remember { MutableInteractionSource() }
                            FilledIconButton(
                                onAdd,
                                Modifier.size(48.dp).pressFeedback(interactions),
                                interactionSource = interactions,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = colors.navigationAction,
                                    contentColor = colors.onNavigationAction,
                                ),
                            ) {
                                Icon(Icons.Rounded.Add, "Quick actions", Modifier.size(28.dp))
                            }
                        }
                    val iconScale by
                        animateFloatAsState(
                            if (motion && i == selected) 1.04f else 1f,
                            tween(if (motion) AppMotion.Quick else 0),
                            label = "navigation icon",
                        )
                    val labelStyle = LocalTextStyle.current.copy(
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                        fontFamily =
                            if (i == selected) MaterialTheme.typography.headlineMedium.fontFamily
                            else MaterialTheme.typography.bodyLarge.fontFamily,
                    )
                    val labelWidth = textMeasurer.measure(label, labelStyle, softWrap = false).size.width
                    val labelScale = minOf(1f, with(LocalDensity.current) { (slot - 16.dp).toPx() } / labelWidth)
                    Column(
                        Modifier.weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .selectable(selected == i, role = Role.Tab, onClick = { onSelect(i) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            icons[i],
                            null,
                            Modifier.size(26.dp).graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                            tint = if (i == selected) colors.navigationSelectedContent else colors.navigationIcon,
                        )
                        Text(
                            label,
                            style = labelStyle.copy(fontSize = 12.sp * labelScale, lineHeight = 16.sp * labelScale),
                            color = if (i == selected) colors.navigationSelectedContent else colors.navigationLabel,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
