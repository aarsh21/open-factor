package org.openfactor.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How the code was compiled is decided by measure.py, so that both builds are timed in the same state. */
@OptIn(ExperimentalMacrobenchmarkApi::class)
internal val AsInstalled = CompilationMode.Ignore()

internal val iterations: Int get() = InstrumentationRegistry.getArguments().getString("iterations")?.toInt() ?: 8

/** From the tap on the icon to the first frame, and to the frame that says the app can be used. */
@OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    @Before fun safe() = requireDisposable()

    @Test fun cold() = start(StartupMode.COLD)

    @Test fun warm() = start(StartupMode.WARM)

    /** The usual morning: something was logged since the last launch, which also gives the app a new checkpoint to keep. */
    @Test fun coldAfterLogging() = start(StartupMode.COLD) { App(this).run { open(); logUsualFood() } }

    private fun start(mode: StartupMode, before: MacrobenchmarkScope.() -> Unit = {}) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), UsableMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = AsInstalled,
        startupMode = mode,
        iterations = iterations,
        setupBlock = { before(); pressHome() },
    ) {
        startActivityAndWait()
        App(this).find(App.TAB_WORKOUT)
    }
}
