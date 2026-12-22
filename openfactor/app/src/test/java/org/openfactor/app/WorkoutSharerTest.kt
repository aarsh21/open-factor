package org.openfactor.app

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.ExerciseSessionRecord
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The engine is shared with food and proven there; this is what workouts add. */
class WorkoutSharerTest {
    @get:Rule val folder = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 22)
    private val start = today.atTime(18, 0).atZone(zone).toInstant()
    private val records = LinkedHashMap<String, ExerciseSessionRecord>()
    private var grants = HealthConnectAction.SHARE_WORKOUTS.permissions
    private var failure: Exception? = null
    private var version = 0L
    private fun sharer() = HealthSharers.workouts(HealthConnectTransfers({ HealthConnectAvailability.AVAILABLE }, { client }),
        ShareStore(File(folder.root, "workout-sharing.json")), { ++version }, { today.atTime(21, 0).atZone(zone).toInstant() }, { zone })

    private fun workout(id: String, from: Instant = start, set: LoggedSet = LoggedSet(weightKg = 60.0, reps = 8, completed = true)) =
        Workout(id, "Upper A", from.toEpochMilli(), from.plusSeconds(3_000).toEpochMilli(),
            listOf(SessionExercise(exerciseId = "bench", sets = listOf(set))), notes = "Private note", pausedDurationMs = 300_000)

    @Test fun aSessionSaysOnlyWhatIsKnown() = runBlocking {
        sharer().turnOn(listOf(workout("a"), workout("run", start.minusSeconds(9_000), LoggedSet(durationSeconds = 900.0, distanceMeters = 3_000.0, completed = true))))
        val record = records.getValue("open-factor:workout:a")
        assertEquals("Upper A", record.title)
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, record.exerciseType)
        assertEquals(start, record.startTime)
        assertEquals("less the five minutes paused", start.plusSeconds(2_700), record.endTime)
        assertEquals(zone.rules.getOffset(start), record.startZoneOffset)
        assertNull("notes are personal", record.notes)
        assertTrue("no set has a recorded time", record.segments.isEmpty() && record.laps.isEmpty())
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, records.getValue("open-factor:workout:run").exerciseType)
    }

    @Test fun workoutsNeedTheirOwnAccess() = runBlocking {
        assertEquals(setOf("android.permission.health.WRITE_EXERCISE"), HealthConnectAction.SHARE_WORKOUTS.permissions)
        grants = healthConnectReadPermissions + HealthConnectAction.SHARE_FOOD.permissions
        val sharer = sharer()
        sharer.turnOn(listOf(workout("a")))
        assertEquals(ShareProblem.ACCESS_OFF, sharer.status.value.problem)
        assertTrue(records.isEmpty())
    }

    @Test fun editsDeletionsFailuresAndRestartsLeaveExactlyTheHistory() = runBlocking {
        val sharer = sharer()
        failure = IOException("busy")
        sharer.turnOn(listOf(workout("a")))
        assertEquals(ShareProblem.FAILED, sharer.status.value.problem)
        failure = null
        sharer.sync(listOf(workout("a"), workout("b")))
        assertEquals(2, records.size)
        val versions = version
        sharer().sync(listOf(workout("a"), workout("b")))
        assertEquals("nothing to write again", versions, version)
        sharer.sync(listOf(workout("b").copy(name = "Pull")))
        assertEquals("Pull", records.values.single().title)
        sharer.turnOff()
        sharer.sync(emptyList())
        assertEquals(1, records.size)
        sharer.removeAll()
        assertTrue(records.isEmpty())
    }

    private val permissions = object : PermissionController {
        override suspend fun getGrantedPermissions() = grants
        override suspend fun revokeAllPermissions() = error("Not used")
    }
    private val client = Proxy.newProxyInstance(HealthConnectClient::class.java.classLoader, arrayOf(HealthConnectClient::class.java)) { _, method, args ->
        if (method.name == "getPermissionController") return@newProxyInstance permissions
        failure?.let { throw it }
        when (method.name) {
            "insertRecords" -> {
                (args!![0] as List<*>).map { it as ExerciseSessionRecord }.forEach { records[it.metadata.clientRecordId!!] = it }
                null
            }
            "deleteRecords" -> {
                assertEquals("food is never touched", ExerciseSessionRecord::class, args!![0])
                if (args[1] is List<*>) (args[2] as List<*>).forEach { records.remove(it) } else records.clear()
                Unit
            }
            else -> error("Unexpected provider operation: ${method.name}")
        }
    } as HealthConnectClient
}
