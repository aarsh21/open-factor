package org.openfactor.app

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt-in proof against Android's own Health Connect, never a fake. Grant only the write permission first:
 * `adb shell pm grant org.openfactor.app android.permission.health.WRITE_EXERCISE`, then pass
 * `-e healthWorkoutSharing true`. It clears the workouts this app wrote on that device.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutSharingProviderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now()
    private val file by lazy { File(context.cacheDir, "workout-sharing-test.json") }
    private fun sharer() = HealthSharers.workouts(HealthConnectTransfers(context), ShareStore(file), HealthConnectVersions(context)::reserve)

    /** Just after midnight, so that today's workout is over whenever this runs. */
    private fun workout(id: String, daysAgo: Long = 1, seconds: Long = 3_600, name: String = "Upper A", set: LoggedSet = LoggedSet(weightKg = 60.0, reps = 8, completed = true)): Workout {
        val start = today.minusDays(daysAgo).atStartOfDay(zone).toInstant()
        return Workout(id, name, start.toEpochMilli(), start.plusSeconds(seconds).toEpochMilli(),
            listOf(SessionExercise(exerciseId = "bench", sets = listOf(set))))
    }

    private val own = setOf(DataOrigin(context.packageName))
    private fun written() = runBlocking {
        client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, TimeRangeFilter.after(today.minusDays(700).atStartOfDay(zone).toInstant()), own))
            .records.associateBy { it.metadata.clientRecordId!!.substringAfterLast(':') }
    }

    @Test fun healthConnectHoldsExactlyTheFinishedWorkouts() = runBlocking {
        assumeTrue("Needs a real provider and the write permission",
            InstrumentationRegistry.getArguments().getString("healthWorkoutSharing") == "true")
        file.delete()
        try {
            val sharer = sharer()
            val run = workout("run", 0, 5, "Morning run", LoggedSet(durationSeconds = 5.0, completed = true))
            val history = listOf(run, workout("a").copy(pausedDurationMs = 600_000))
            sharer.turnOn(history)
            assertNull(sharer.status.value.problem)
            assertEquals("starts today", setOf("run"), written().keys)
            assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, written().getValue("run").exerciseType)
            sharer.shareEarlier(history)
            val record = written().getValue("a")
            assertEquals("Upper A", record.title)
            assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, record.exerciseType)
            assertEquals(history[1].startedAt, record.startTime.toEpochMilli())
            assertEquals(Duration.ofMinutes(50), Duration.between(record.startTime, record.endTime))
            assertNull(record.notes)
            assertTrue(record.segments.isEmpty())

            // Synced again, restarted, edited, moved to another day, deleted and restored: always one record each.
            sharer.sync(history)
            sharer().sync(history)
            assertEquals(2, written().size)
            val moved = history[1].copy(name = "Push").onDate(today.minusDays(3), zone)
            sharer.sync(listOf(run, moved))
            assertEquals("Push" to moved.startedAt, written().getValue("a").let { it.title to it.startTime.toEpochMilli() })
            assertEquals(2, written().size)
            sharer.sync(listOf(run))
            assertEquals(setOf("run"), written().keys)
            sharer.sync(history)
            // Health Connect only totals activity from apps on its priority list, which a shell grant does not join.
            assertEquals("nothing is counted twice", Duration.ofMinutes(50).plusSeconds(5),
                written().values.map { Duration.between(it.startTime, it.endTime) }.reduce(Duration::plus))

            // A fresh installation has no ledger and still leaves no duplicate or stale record.
            file.delete()
            sharer().turnOn(listOf(run))
            assertEquals(setOf("run"), written().keys)
            // Years of history, one of them left running for two days and one at the same time as another.
            val years = List(620) { workout("n$it", 5 + it.toLong()) } + workout("long", 3, 40 * 3_600) + workout("twin", 5)
            val again = sharer()
            again.shareEarlier(years)
            assertNull(again.status.value.problem)
            assertEquals(years.size, again.status.value.ledger.shared.size)
            assertEquals(Duration.ofHours(40), written().getValue("long").let { Duration.between(it.startTime, it.endTime) })
            again.sync(emptyList())
            assertNull(again.status.value.problem)
            assertEquals(emptySet<String>(), written().keys)
        } finally {
            sharer().removeAll()
            file.delete()
        }
    }
}
