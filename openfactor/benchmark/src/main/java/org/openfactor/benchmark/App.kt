package org.openfactor.benchmark

import android.graphics.Point
import android.os.Build
import android.os.SystemClock
import android.os.Trace
import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice

internal const val PACKAGE = "org.openfactor.app"

/**
 * The journeys log workouts and food in whatever Open Factor is installed. Only the scripts in tooling/performance, which
 * replace the app and its data on an emulator first, say that this is all right.
 */
internal fun requireDisposable() {
    check(Build.HARDWARE in setOf("ranchu", "goldfish") && InstrumentationRegistry.getArguments().getString("disposable") == "true") {
        "This would write into the installed app's data. Start it with tooling/performance/measure.py."
    }
}

/**
 * The installed release app, driven by what it says on screen. Looking for a control asks the app's main thread about
 * its page, so that always happens before an action starts, never while it is measured.
 */
internal class App(private val scope: MacrobenchmarkScope) {
    private val device: UiDevice get() = scope.device

    init { Configurator.getInstance().waitForIdleTimeout = 300 } // A running workout's clock never lets a page be idle.

    fun open() {
        scope.startActivityAndWait()
        find(TAB_WORKOUT)
        SystemClock.sleep(1_500)
    }

    fun find(words: String): Point {
        val end = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < end) {
            device.findObject(By.desc(words))?.let { return it.visibleCenter }
            device.findObject(By.text(words))?.let { return it.visibleCenter }
            SystemClock.sleep(100)
        }
        throw AssertionError("Not on screen: $words")
    }

    /** A control that says [words] among others, well inside the page: one half under its edge can't be tapped. */
    fun findPart(words: String): Point {
        val end = SystemClock.uptimeMillis() + 15_000
        val page = device.displayHeight / 4..device.displayHeight * 3 / 4
        while (SystemClock.uptimeMillis() < end) {
            (device.findObjects(By.descContains(words)) + device.findObjects(By.textContains(words)))
                .firstNotNullOfOrNull { found -> runCatching { found.visibleCenter }.getOrNull()?.takeIf { it.y in page } }
                ?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Not on screen: $words")
    }

    fun click(place: Point) { device.click(place.x, place.y) }

    fun pause(millis: Long) = SystemClock.sleep(millis)

    /** Scrolls down until [words] can be tapped, above the bar that floats over the page. */
    fun reach(words: String) {
        repeat(12) {
            if (device.findObject(By.text(words))?.visibleCenter?.let { it.y < device.displayHeight * 8 / 10 } == true) return
            device.swipe(device.displayWidth / 2, device.displayHeight * 7 / 10, device.displayWidth / 2, device.displayHeight * 4 / 10, 30)
            SystemClock.sleep(500)
        }
        throw AssertionError("Not on the page: $words")
    }

    /** [settle] is how long the action is watched, so it has to outlast everything the tap starts. */
    fun act(name: String, settle: Long = 700, how: () -> Unit) {
        Trace.beginSection(ACTION + name)
        try { how(); SystemClock.sleep(settle) } finally { Trace.endSection() }
    }

    fun tap(words: String, name: String, settle: Long = 700) = find(words).let { place -> act(name, settle) { click(place) } }

    /** Without being counted: on the way to what is measured. */
    fun go(words: String) { click(find(words)); SystemClock.sleep(900) }

    fun logUsualFood() {
        go(TAB_FOOD)
        go("Log snacks")
        click(findPart("Log "))
        SystemClock.sleep(900)
        go("Done")
    }

    fun back() { device.pressBack(); SystemClock.sleep(900) }

    /** One key at a time, at the pace of a quick typist. */
    fun type(text: String, name: String) = act(name) {
        text.forEach { letter ->
            device.pressKeyCode(if (letter == ' ') KeyEvent.KEYCODE_SPACE else if (letter.isDigit()) KeyEvent.KEYCODE_0 + (letter - '0') else KeyEvent.KEYCODE_A + (letter - 'a'))
            SystemClock.sleep(110)
        }
    }

    fun fling(name: String, times: Int = 4, up: Boolean = false) = act(name) {
        val from = device.displayHeight * (if (up) 30 else 75) / 100
        val to = device.displayHeight * (if (up) 75 else 30) / 100
        repeat(times) {
            device.swipe(device.displayWidth / 2, from, device.displayWidth / 2, to, 8)
            SystemClock.sleep(350)
        }
    }

    companion object {
        const val TAB_DASHBOARD = "Dashboard"
        const val TAB_WORKOUT = "Workout"
        const val TAB_FOOD = "Food"
        const val TAB_EXERCISES = "Exercises"
    }
}
