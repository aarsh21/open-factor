package org.openfactor.app

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarData
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
internal fun AppShellContent(ctx: AppShellContext) {
    val currentDestination = ctx.navigator.destination
    val destination = ctx.navigator.contentScreen
    val tab = ctx.navigator.rootTab
    val food by remember(ctx.vm) { derivedStateOf { ctx.data.preferences.foodTracking } }
    LaunchedEffect(food, ctx.navigator.root) { ctx.navigator.foodInBar(food) }
    var scrollEnergy by remember { mutableFloatStateOf(0f) }
    // The message that was up when the person scrolled on. It has been read, so only Undo is left of it.
    var passed by remember { mutableStateOf<SnackbarData?>(null) }
    val rootScroll =
        remember(currentDestination) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && consumed.y != 0f) passed = ctx.snackbar.currentSnackbarData
                    if (
                        currentDestination is AppScreen.Root &&
                            source == NestedScrollSource.UserInput &&
                            android.animation.ValueAnimator.areAnimatorsEnabled()
                    ) {
                        scrollEnergy = (scrollEnergy - consumed.y / 160f).coerceIn(-1f, 1f)
                    }
                    return Offset.Zero
                }
            }
        }
    // Scroll energy changes every scroll frame: observe it outside composition so scrolling a tab
    // never recomposes the shell. Each change restarts the 140ms settle, as a keyed effect did.
    LaunchedEffect(tab) {
        snapshotFlow { scrollEnergy }.collectLatest {
            delay(140)
            scrollEnergy = 0f
        }
    }
    val motion = LocalAppMotionEnabled.current
    val navigation = remember { SeekableTransitionState(destination) }
    var gestureOwner by remember { mutableStateOf<AppDestination?>(null) }
    val scrubbing = gestureOwner != null
    LaunchedEffect(destination) {
        navigation.animateTo(destination)
        gestureOwner = null
    }
    val screenTransition = rememberTransition(navigation, label = "screen")
    PredictiveBackHandler((currentDestination as? AppScreen.Root)?.showsBar != true) { gesture ->
        val from = currentDestination
        val target = ctx.navigator.backDestination(from)
        val revealed = target?.contentScreen
        try {
            gesture.collect { event ->
                // The gesture scrubs the same pop transition a tap would play, so lifting the
                // finger continues from exactly where the screen already is.
                if (ctx.navigator.destination == from && motion && revealed != null && revealed != navigation.currentState) {
                    gestureOwner = from
                    navigation.seekTo(event.progress, revealed)
                }
            }
            ctx.navigator.back(from)
        } catch (cancelled: CancellationException) {
            ctx.scope.launch {
                if (gestureOwner == from && ctx.navigator.destination == from) {
                    navigation.animateTo(from.contentScreen)
                    if (gestureOwner == from) gestureOwner = null
                }
            }
            throw cancelled
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = OF.background,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            if (ctx.vm.isLarp) LarpNotice()
            else PersistenceStatusNotice(ctx.vm.persistence, ctx.vm::retryPersistence, ctx.vm::dismissPersistenceFailure)
        },
        snackbarHost = {
            MessageHost(
                ctx.snackbar,
                Modifier.padding(
                    bottom = when (currentDestination) {
                        is AppScreen.Root -> if (currentDestination.showsBar) 94.dp else 0.dp
                        is AppScreen.Session, is AppScreen.HistoryEdit -> ctx.ui.sessionInset
                        is AppScreen.HistoryDetail -> ctx.ui.summaryInset
                        is AppScreen.FoodSearch, is AppScreen.FoodMeal -> 76.dp // Above what the page ends with.
                        else -> 0.dp
                    }
                ).windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)), // Never behind the keyboard.
            ) { message ->
                val shownOn = remember(message) { currentDestination }
                passed === message || currentDestination != shownOn
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().background(OF.background)) {
            screenTransition.AnimatedContent(
                Modifier.fillMaxSize().nestedScroll(rootScroll).padding(top = padding.calculateTopPadding()),
                transitionSpec = { appTransition(motion, scrubbing) },
                contentKey = { it.transitionKey },
            ) { screen ->
                // Without motion there is nothing to watch leave: never stack two opaque screens.
                if (motion || screen == screenTransition.targetState) {
                    val below = PaddingValues(bottom = if (screen is AppScreen.Root) 0.dp else padding.calculateBottomPadding())
                    // Consumed, so a page's imePadding does not add the navigation bar a second time above the keyboard.
                    Column(Modifier.fillMaxSize().padding(below).consumeWindowInsets(below)) { AppScreenRoutes(ctx, screen) }
                }
            }
            // Content dissolves under the floating bar instead of being cut by it.
            screenTransition.AnimatedVisibility(
                { it is AppScreen.Root && it.showsBar }, Modifier.align(Alignment.BottomCenter),
                enter = if (motion) fadeIn(tween(AppMotion.Step)) else EnterTransition.None,
                exit = if (motion) fadeOut(tween(AppMotion.Quick)) else ExitTransition.None,
            ) { ScrollEdgeFade(padding.calculateBottomPadding() + 104.dp) }
            // The bar belongs to the root screens, so it rides the same (scrubbable) transition:
            // it sinks away as a screen pushes over it and rises back when that screen pops.
            screenTransition.AnimatedVisibility(
                { it is AppScreen.Root && it.showsBar },
                Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()),
                enter = if (!motion) EnterTransition.None else
                    fadeIn(tween(AppMotion.Step, easing = AppMotion.EaseOut)) +
                        // Never longer than the screen pop, or a back gesture would outrun its own scrub.
                        slideInVertically(tween(AppMotion.Step, easing = AppMotion.EaseOut)) { it / 2 },
                exit = if (!motion) ExitTransition.None else
                    fadeOut(tween(AppMotion.Quick)) +
                        slideOutVertically(tween(AppMotion.State, easing = AppMotion.EaseOut)) { it / 3 },
            ) {
                WorkoutNavigation(
                    bottomTabs(food),
                    tab,
                    { scrollEnergy },
                    onAdd = {
                        ctx.ui.overlay = ShellOverlay.SHORTCUTS
                    },
                    onSelect = ctx.navigator::selectTab,
                )
            }
        }
    }
}
