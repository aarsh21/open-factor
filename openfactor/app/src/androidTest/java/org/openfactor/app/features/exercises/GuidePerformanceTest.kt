package org.openfactor.app

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in only: actual HTTPS exercise guides, no production account or fabricated playback events. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class GuidePerformanceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun player(view: View): PlayerView? {
        if (view is PlayerView) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            player(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private class Timing(val start: Long) : AnalyticsListener {
        var attached = -1L
        var decoder = -1L
        @Volatile var frame = -1L

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
        ) {
            if (decoder < 0) decoder = initializedTimestampMs - start
        }

        override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
            if (frame < 0) frame = renderTimeMs - start
        }
    }

    // Waiting for Compose to become idle before listening can miss a frame rendered during
    // navigation and accidentally measure the next angle instead. Observe the first layout.
    private fun observePlayer(scenario: ActivityScenario<MainActivity>, timing: Timing) {
        scenario.onActivity { activity ->
            val root = activity.window.decorView
            val observer = root.viewTreeObserver
            observer.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val engine = player(root)?.player as? ExoPlayer ?: return true
                    observer.removeOnPreDrawListener(this)
                    timing.attached = SystemClock.elapsedRealtime() - timing.start
                    engine.addAnalyticsListener(timing)
                    return true
                }
            })
        }
    }

    private fun await(label: String) {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(label, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun capture(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: error("Missing screenshot")
        File(context.filesDir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun openBrowseReturnAndRevisit() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ofGuideTiming") == "true" && context.packageName.endsWith(".verification"))
        val store = WorkoutStore(context)
        check(!SyncVault.exists(context) && store.load() == AppData()) { "Requires a fresh verification installation" }
        val fast = InstrumentationRegistry.getArguments().getString("ofFast") == "true"
        val prefs = if (fast) Preferences(videoStreaming = VideoStreaming.valueOf("FAST_UNMETERED")) else Preferences()
        store.save(AppData(onboarding = OnboardingState(completed = true), preferences = prefs))
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                await("Start workout")
                val open = SystemClock.elapsedRealtime()
                ui.onNodeWithText("Exercises").performClick()
                val titles = listOf("Barbell Romanian Deadlift", "Bent-Over Barbell Row", "Cable Rope Triceps Pushdown")
                val app = context.applicationContext as OpenFactorApplication
                val catalog = checkNotNull(app.exerciseLibrary.snapshot).catalog
                await("${catalog.count { !it.archived }} exercises")
                Log.i("GuideTiming", "library_ms=${SystemClock.elapsedRealtime() - open}")
                val order = ExerciseSearchIndexes.forExercises(catalog).search("").filterNot { it.archived }
                repeat(3) { pass ->
                    for ((i, title) in titles.withIndex()) {
                        val list = hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(
                            androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange,
                        )
                        ui.onNode(list).performScrollToIndex(order.indexOfFirst { it.name.equals(title, ignoreCase = true) })
                        val row = ui.onNodeWithText(title, ignoreCase = true).performScrollTo()
                        ui.waitForIdle()
                        val dwell = InstrumentationRegistry.getArguments().getString("ofBrowseMs")?.toLong() ?: 0L
                        // Allow the same browse time for every build, including the previous APK.
                        if (dwell > 0) {
                            ui.mainClock.advanceTimeBy(dwell)
                            SystemClock.sleep(dwell)
                        }
                        if (fast) {
                            val exercise = order.first { it.name.equals(title, ignoreCase = true) }
                            val location = checkNotNull(context.guideCamera(exercise, 0))
                            val bytes = ExerciseVideoCache.cache(context).getCachedBytes(location.cacheKey, 0, GUIDE_PREFIX_BYTES.toLong())
                            Log.i("GuideTiming", "prefix_bytes=$bytes")
                        }
                        val timing = Timing(SystemClock.elapsedRealtime())
                        observePlayer(scenario, timing)
                        row.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                        var playing = -1L
                        ui.waitUntil(25_000) {
                            scenario.onActivity { activity ->
                                val engine = player(activity.window.decorView)?.player as? ExoPlayer ?: return@onActivity
                                if (engine.isPlaying && playing < 0) playing = SystemClock.elapsedRealtime() - timing.start
                                if (timing.frame >= 0 && playing >= 0) {
                                    check(engine.currentMediaItemIndex == 0) { "$title skipped the first camera" }
                                    engine.removeAnalyticsListener(timing)
                                }
                            }
                            playing >= 0 && timing.frame >= 0
                        }
                        assertTrue("$title never rendered", timing.frame >= 0)
                        Log.i("GuideTiming", "pass=$pass guide=$i attached_ms=${timing.attached} decoder_ms=${timing.decoder} " +
                            "frame_ms=${timing.frame} playing_ms=$playing")
                        SystemClock.sleep(650)
                        if (pass == 0) capture("guide-$i")
                        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                        await("Search exercises")
                        ui.waitForIdle()
                    }
                }
            }
        } finally { store.save(AppData()) }
    }
}
