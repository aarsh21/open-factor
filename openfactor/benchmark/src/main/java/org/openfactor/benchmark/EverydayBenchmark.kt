package org.openfactor.benchmark

import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Each journey starts in a fresh process, as it does after a day away. */
@OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class EverydayBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()
    @Before fun safe() = requireDisposable()

    @Test fun tabs() = time(Journey.TABS)
    @Test fun workout() = time(Journey.WORKOUT)
    @Test fun food() = time(Journey.FOOD)
    @Test fun exercises() = time(Journey.EXERCISES)
    @Test fun history() = time(Journey.HISTORY)
    @Test fun dashboard() = time(Journey.DASHBOARD)
    @Test fun photos() = time(Journey.PHOTOS)

    private fun time(journey: Journey) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(ActionMetric(journey.actions), FrameTimingMetric()),
        compilationMode = AsInstalled,
        iterations = iterations,
        setupBlock = { killProcess(); App(this).run { open(); journey.way(this) } },
    ) { journey.steps(App(this)) }
}
