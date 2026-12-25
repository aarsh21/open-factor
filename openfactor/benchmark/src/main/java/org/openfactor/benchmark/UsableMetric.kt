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
        // The mark says whose it is. The table of processes often has no name for one that started during the trace.
        val ready = traceSession.query("SELECT ts FROM slice WHERE name GLOB 'reportFullyDrawn() for {$PACKAGE/*' AND ts > $start ORDER BY ts LIMIT 1").map { it.long("ts") }.single()
        return listOf(Measurement("usableMs", (ready - start) / 1e6))
    }
}
