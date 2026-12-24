package org.openfactor.benchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.Metric.CaptureInfo
import androidx.benchmark.macro.Metric.Measurement
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.traceprocessor.TraceProcessor

/**
 * What the app's main thread did for each named action of a journey, read from the system trace:
 *
 * - `ResponseMs`: from the touch or key reaching the app until the next frame is prepared.
 * - `LongestFrameMs`: the longest frame of the action. Nothing on screen moves for that long.
 * - `LateMs`: by how much its frames together missed 60 Hz.
 * - `MainMs`: how long the main thread was running or waiting for the disk.
 *
 * Waiting for the render thread is left out. An emulator draws in software and builds its shaders there, which says
 * nothing about a phone and would hide what the app itself does. The app is not touched for any of this: every slice
 * is written by Android itself.
 */
@OptIn(ExperimentalMetricApi::class)
internal class ActionMetric(private val actions: List<String>) : TraceMetric() {
    override fun getMeasurements(captureInfo: CaptureInfo, traceSession: TraceProcessor.Session): List<Measurement> {
        fun read(sql: String) = traceSession.query(sql).map { it.long("ts")..it.long("ts") + it.long("dur") }.toList()
        val main = traceSession.query("SELECT utid FROM thread JOIN process USING (upid) WHERE process.name = '$PACKAGE' AND is_main_thread = 1")
            .map { it.long("utid") }.joinToString()
        fun slices(name: String) = read("SELECT slice.ts AS ts, slice.dur AS dur FROM slice JOIN thread_track ON slice.track_id = thread_track.id " +
            "WHERE utid IN ($main) AND slice.name GLOB '$name' AND slice.dur > 0 ORDER BY ts")
        val inputs = slices("deliverInputEvent*")
        val renderer = slices("postAndWait")
        val frames = slices("Choreographer#doFrame [0-9]*")
        val busy = read("SELECT ts, dur FROM thread_state WHERE utid IN ($main) AND (state = 'Running' OR state = 'D') AND dur > 0 ORDER BY ts")
        fun List<LongRange>.within(range: LongRange) = sumOf { (minOf(it.last, range.last) - maxOf(it.first, range.first)).coerceAtLeast(0) }
        fun own(range: LongRange) = range.last - range.first - renderer.within(range)
        return actions.flatMap { action ->
            val windows = read("SELECT ts, dur FROM slice WHERE name = '$ACTION$action' ORDER BY ts")
            check(windows.isNotEmpty()) { "The trace has no action named $action" }
            val seen = windows.map { window ->
                // A tap is a press and a release; what happens on release is what was asked for.
                val asked = inputs.filter { it.first in window }.let { if (it.size in 1..2) it.last() else it.firstOrNull() }?.first ?: window.first
                val drawn = frames.filter { it.last in asked..window.last }
                val first = drawn.firstOrNull { it.first >= asked } ?: drawn.firstOrNull()
                listOf(
                    "ResponseMs" to (first?.let { own(asked..it.last) } ?: 0),
                    "LongestFrameMs" to (drawn.maxOfOrNull(::own) ?: 0),
                    "LateMs" to drawn.sumOf { (own(it) - FRAME).coerceAtLeast(0) },
                    "MainMs" to busy.within(asked..window.last),
                )
            }
            // An action done several times in one journey counts as its slowest one, except for what adds up.
            seen.first().indices.map { index ->
                val name = seen.first()[index].first
                val values = seen.map { it[index].second }
                Measurement(action.split(' ').joinToString("") { it.replaceFirstChar(Char::uppercase) }.replaceFirstChar(Char::lowercase) + name,
                    (if (name == "MainMs" || name == "LateMs") values.sum() else values.max()) / 1e6)
            }
        }
    }

    private companion object { const val FRAME = 16_700_000L }
}

/** Marks an action in the trace, so that only what it caused is counted. */
internal const val ACTION = "act: "
