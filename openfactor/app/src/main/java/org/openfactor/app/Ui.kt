package org.openfactor.app

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Tab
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
    /** Training is [accent]; food has its own warmth. A filled plane, and the ink that sits on it. */
    val food: Color @Composable get() = LocalPalette.current.food
    val onFood: Color @Composable get() = LocalPalette.current.onFood
    /** The same warmth thin enough for icons and marks drawn straight on the page. */
    val foodMark: Color @Composable get() = LocalPalette.current.foodMark
    // Original names, kept so existing callers follow the palette as well.
    val blue: Color @Composable get() = accent
    val green: Color @Composable get() = complete
    /** Three radii, by role: a surface that groups, a control you press, a field you fill. */
    val shape = RoundedCornerShape(18.dp)
    val action = RoundedCornerShape(50)
    val field = RoundedCornerShape(10.dp)
}

@Composable
fun OpenFactorTheme(
    theme: AppTheme = AppTheme.DARK,
    palette: AppPalette = AppPalette.CHARCOAL,
    vibration: Boolean = true,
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
        shapes = AppShapes,
        content = {
            CompositionLocalProvider(LocalConfiguration provides appConfiguration,
                LocalAppMotionEnabled provides motionEnabled, LocalPalette provides colors, LocalFeel provides rememberFeel(vibration),
                LocalHapticFeedback provides if (vibration) LocalHapticFeedback.current else NoHaptics, content = content)
        },
    )
}

// Menus take this shape. Material's 4 dp corner looks sharp beside everything else here.
private val AppShapes = Shapes(extraSmall = RoundedCornerShape(18.dp))

@Composable
internal fun WorkoutNavigation(
    tabs: List<AppTab>,
    selected: AppTab,
    scrollEnergy: () -> Float,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (AppTab) -> Unit,
) {
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    val motion = LocalAppMotionEnabled.current
    val colors = OF.palette
    // The quick action occupies the middle slot, which the pill passes under and never rests on.
    val position by slidingPosition(if (index < 2) index else index + 1, "navigation pill")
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
        // Only the material responds to scroll. The touch targets stay at their fixed anchor.
        Box(Modifier.fillMaxWidth().height(66.dp).selectableGroup()) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val drift = scrollDrift.value
                        translationY = drift * 2.dp.toPx()
                        scaleX = 1f - kotlin.math.abs(drift) * .008f
                        shadowElevation = (6.dp.toPx() + kotlin.math.abs(drift) * 3.dp.toPx())
                        shape = OF.action
                        clip = true
                    }
                    .background(colors.navigation)
                    .border(1.dp, colors.navigationRim, OF.action),
            )
            Row(Modifier.fillMaxSize().padding(4.dp)) {
                tabs.forEachIndexed { i, tab ->
                    if (i == 2) Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(OF.action)
                            // The pill sets off at once; a ripple beside it would be a second highlight.
                            .selectable(selected == tab, remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = { onSelect(tab) }),
                    ) { NavigationLabel(tab.item, selected == tab, colors.navigationIcon, colors.navigationLabel) }
                }
            }
            // The pill carries its own lit copy of the labels: a glyph lights up exactly where the pill's
            // edge crosses it, read while drawing, so a tab change never recomposes the bar per frame. One layer
            // keeps the moving edge from redrawing the bar around it, the other keeps the labels from being redrawn.
            Row(
                Modifier.fillMaxSize().graphicsLayer().padding(4.dp).clearAndSetSemantics { }.drawWithContent {
                    drawInSlidingPill(position, tabs.size + 1, colors.navigationSelected)
                }.graphicsLayer(),
            ) {
                tabs.forEachIndexed { i, tab ->
                    if (i == 2) Spacer(Modifier.weight(1f))
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        NavigationLabel(tab.item, true, colors.navigationSelectedContent, colors.navigationSelectedContent)
                    }
                }
            }
            val interactions = remember { MutableInteractionSource() }
            FilledIconButton(
                onAdd,
                Modifier.align(Alignment.Center).size(48.dp).pressFeedback(interactions),
                interactionSource = interactions,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.navigationAction,
                    contentColor = colors.onNavigationAction,
                ),
            ) {
                Icon(Icons.Rounded.Add, "Quick actions", Modifier.size(28.dp))
            }
        }
    }
}

private val AppTab.item: Pair<String, ImageVector> get() = when (this) {
    AppTab.DASHBOARD -> "Dashboard" to Icons.Rounded.Dashboard
    AppTab.WORKOUT -> "Workout" to Icons.Rounded.FitnessCenter
    AppTab.FOOD -> "Food" to Icons.Rounded.Restaurant
    AppTab.EXERCISES -> "Exercises" to Icons.Rounded.Search
    AppTab.SETTINGS -> "Settings" to Icons.Rounded.AccountCircle
}

/** The label shrinks to its slot rather than truncating, because a clipped tab name names nothing. */
@Composable
private fun NavigationLabel(item: Pair<String, ImageVector>, strong: Boolean, icon: Color, label: Color) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val style = LocalTextStyle.current.copy(
            fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium,
        )
        val width = measurer.measure(item.first, style, softWrap = false).size.width
        val scale = minOf(1f, with(LocalDensity.current) { (maxWidth - 8.dp).toPx() } / width)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(item.second, null, Modifier.size(26.dp).then(if (item.second == AppTab.SETTINGS.item.second) Modifier.updateDot() else Modifier), tint = icon)
            Text(item.first, style = style.copy(fontSize = 12.sp * scale, lineHeight = 16.sp * scale), color = label, maxLines = 1)
        }
    }
}
