package org.openfactor.benchmark

import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.Metric.CaptureInfo
import androidx.benchmark.macro.Metric.Measurement
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.traceprocessor.TraceProcessor

/**
 * `usableMs`: from the tap on the icon until the app says its page is ready, with the saved records on it.
 * `timeToFullDisplayMs` goes on until that frame is on the glass, which on an emulator is mostly its slow drawing.
 */
@OptIn(ExperimentalMetricApi::class)
internal class UsableMetric : TraceMetric() {
    override fun getMeasurements(captureInfo: CaptureInfo, traceSession: TraceProcessor.Session): List<Measurement> {
        // The system's own mark. Perfetto's table of launches is sometimes empty for one that reuses the process.
        val start = traceSession.query("SELECT ts FROM slice WHERE name GLOB 'launchingActivity#*' AND name NOT GLOB '*:*' ORDER BY ts DESC LIMIT 1").map { it.long("ts") }.single()
        val ready = traceSession.query("SELECT slice.ts AS ts FROM slice JOIN thread_track ON slice.track_id = thread_track.id JOIN thread USING (utid) JOIN process USING (upid) " +
            "WHERE process.name = '$PACKAGE' AND slice.name GLOB 'reportFullyDrawn*' AND slice.ts > $start ORDER BY ts LIMIT 1").map { it.long("ts") }.single()
        return listOf(Measurement("usableMs", (ready - start) / 1e6))
    }
}
