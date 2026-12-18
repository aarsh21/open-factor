package org.openfactor.app

import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong

/**
 * Keep Health Connect's priority-adjusted total unless even the highest concurrent
 * source rates cannot explain it. Counts within a record are spread uniformly;
 * split at every boundary so switching watches mid-walk doesn't lose either tail.
 */
internal class StepOverlapCheck(private val zone: ZoneId, private val dates: ClosedRange<LocalDate>) {
    private data class Change(val at: Long, val source: String, val rate: Double)
    private val changes = mutableMapOf<LocalDate, MutableList<Change>>()

    fun add(record: StepsRecord) {
        val start = record.startTime.toEpochMilli()
        val end = record.endTime.toEpochMilli()
        if (end <= start || record.count <= 0) return
        val rate = record.count.toDouble() / (end - start)
        val source = record.metadata.dataOrigin.packageName
        val clock = record.startZoneOffset ?: zone
        var date = maxOf(record.startTime.atZone(clock).toLocalDate(), dates.start)
        while (date <= dates.endInclusive) {
            val from = maxOf(start, date.atStartOfDay(clock).toInstant().toEpochMilli())
            if (from >= end) break
            val next = date.plusDays(1)
            val until = minOf(end, next.atStartOfDay(clock).toInstant().toEpochMilli())
            val events = changes.getOrPut(date) { mutableListOf() }
            events.add(Change(from, source, rate))
            events.add(Change(until, source, -rate))
            date = next
        }
    }

    fun adjust(day: HealthConnectStepDay): HealthConnectStepDay {
        val events = changes[day.date] ?: return day
        if (events.all { it.source == events.first().source }) return day
        events.sortBy { it.at }
        val rates = mutableMapOf<String, Double>()
        var previous = events.first().at
        var merged = 0.0
        var raw = 0.0
        for ((at, source, change) in events) {
            if (at > previous) {
                merged += (at - previous) * (rates.values.maxOrNull() ?: 0.0)
                raw += (at - previous) * rates.values.sum()
                previous = at
            }
            rates[source] = (rates[source] ?: 0.0) + change
        }
        // Incomplete raw access or a different day boundary is not evidence of duplication.
        if (raw.roundToLong() < day.count) return day
        return day.copy(count = minOf(day.count, merged.roundToLong()))
    }
}

/**
 * Each reading is filed under the calendar date where it was taken: its own recorded zone offset,
 * else [zone]. A later device time-zone change cannot move it to another date. Local IDs derive from
 * the provider record ID (else origin, instant and value), so re-imports replace the same reading.
 * [dates] drops readings whose own date falls outside the requested window.
 */
fun healthConnectScaleWeights(
    weights: List<WeightRecord>,
    bodyFat: List<BodyFatRecord>,
    zone: ZoneId,
    ownPackage: String,
    dates: ClosedRange<LocalDate>? = null,
): List<ScaleWeightRecord> {
    fun day(time: Instant, offset: ZoneOffset?): LocalDate =
        if (offset != null) time.atOffset(offset).toLocalDate() else time.atZone(zone).toLocalDate()
    val fats = bodyFat.filter { it.metadata.dataOrigin.packageName != ownPackage }
        .groupBy { day(it.time, it.zoneOffset) }
        .mapValues { (_, records) -> records.maxBy { it.time } }
    return weights.filter {
            it.metadata.dataOrigin.packageName != ownPackage &&
                it.weight.inKilograms.isFinite() && it.weight.inKilograms > 0 && it.weight.inKilograms <= 5000
        }
        .groupBy { day(it.time, it.zoneOffset) }
        .filterKeys { dates == null || it in dates }
        .map { (date, records) ->
            // maxBy keeps the first record on equal timestamps, as the source's strict > does.
            val weight = records.maxBy { it.time }
            val fat = fats[date]?.percentage?.value?.let {
                BigDecimal.valueOf(it).setScale(1, RoundingMode.HALF_UP).toDouble()
            }?.takeIf { it in 0.0..100.0 }
            val origin = weight.metadata.dataOrigin.packageName
            ScaleWeightRecord(
                id = healthConnectRecordId(weight.metadata.id.takeIf { it.isNotBlank() }
                    ?: "$origin@${weight.time.toEpochMilli()}:${weight.weight.inKilograms}"),
                date = date,
                weightKg = weight.weight.inKilograms,
                bodyFatPercent = fat,
                healthConnectOrigin = origin,
            ).also { it.validate() }
        }
}

/** Local IDs use the platform's client-ID upsert contract, without deleting a health-store range. */
fun healthConnectScaleExport(
    records: List<ScaleWeightRecord>,
    zone: ZoneId,
    version: Long,
    includeWeight: Boolean,
    includeBodyFat: Boolean,
): List<Record> = records.filter { it.healthConnectOrigin == null }.flatMap { record ->
    record.validate()
    val at = record.date.atStartOfDay(zone)
    buildList {
        if (includeWeight) add(WeightRecord(
            time = at.toInstant(), zoneOffset = at.offset,
            weight = Mass.kilograms(record.weightKg),
            metadata = Metadata.manualEntry("open-factor:weight:${record.id}", version),
        ))
        if (includeBodyFat && record.bodyFatPercent != null) add(BodyFatRecord(
            time = at.toInstant(), zoneOffset = at.offset,
            percentage = Percentage(requireNotNull(record.bodyFatPercent)),
            metadata = Metadata.manualEntry("open-factor:fat:${record.id}", version),
        ))
    }
}

/**
 * Ten-second sequential WORKOUT segments and max(elapsed, count * 10s) follow the source.
 * Local eligibility uses completed actuals, not source persisted skipped flags. One segment represents
 * one logical set; repetitions sum its completed side/component logs (a local export policy).
 */
fun healthConnectWorkoutExport(workout: Workout, zone: ZoneId, version: Long): ExerciseSessionRecord? {
    val finished = workout.finishedAt ?: return null
    val sets = workout.exercises.flatMap { it.logicalSets() }.filterNot { it.root.warmup }.map { group -> group.logs.filter {
        it.completed && !it.warmup && (
            (it.reps ?: 0) > 0 || (it.weightKg ?: 0.0) > 0 ||
                (it.durationSeconds ?: 0.0) > 0 || (it.distanceMeters ?: 0.0) > 0
            )
    } }.filter { it.isNotEmpty() }
    val elapsed = (finished - workout.startedAt - workout.pausedDurationMs).coerceAtLeast(0)
    val duration = maxOf(elapsed, sets.size * 10_000L)
    // Android rejects equal endpoints. Do not invent a time for a zero-set, zero-duration session.
    if (duration == 0L) return null
    val start = Instant.ofEpochMilli(workout.startedAt)
    val end = start.plusMillis(duration)
    val segments = sets.mapIndexed { index, set ->
        ExerciseSegment(
            startTime = start.plusSeconds(index * 10L),
            endTime = start.plusSeconds((index + 1) * 10L),
            segmentType = ExerciseSegment.EXERCISE_SEGMENT_TYPE_OTHER_WORKOUT,
            repetitions = set.sumOf { it.reps ?: 0 },
        )
    }
    return ExerciseSessionRecord(
        startTime = start, startZoneOffset = zone.rules.getOffset(start),
        endTime = end, endZoneOffset = zone.rules.getOffset(end),
        exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT,
        title = workout.name, notes = workout.notes.takeIf { it.isNotBlank() },
        segments = segments,
        metadata = Metadata.manualEntry("open-factor:workout:${workout.id}", version),
    )
}
