package org.openfactor.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Notes which code the everyday journeys run, so Android compiles it before the first launch. Runs only when asked to. */
@RunWith(AndroidJUnit4::class)
class ProfileRecorder {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun record() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("record") == "true")
        requireDisposable()
        rule.collect(PACKAGE, maxIterations = 2, stableIterations = 2) {
            Journey.entries.forEach { journey ->
                killProcess()
                App(this).run { open(); journey.way(this); journey.steps(this) }
            }
        }
    }
}
