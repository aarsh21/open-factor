package org.openfactor.app

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncWireContractTest {
    private fun fixtureFile(): File {
        var dir = File(System.getProperty("user.dir")!!).absoluteFile
        while (true) {
            val candidate = File(dir, "contracts/sync/v1/examples/workout.json")
            if (candidate.isFile) return candidate
            dir = dir.parentFile ?: error("contracts/sync/v1/examples/workout.json not found")
        }
    }

    private fun fixtureObject(): JSONObject = JSONObject(fixtureFile().readText())

    @Test fun syntheticFinishedWorkoutRoundTripsThroughDataCodec() {
        val fixture = fixtureObject()
        val workout = DataCodec.decodeHistory(JSONArray().put(fixture).toString()).single()

        assertNotNull(workout.finishedAt)
        assertEquals("workout-synthetic-finished-1", workout.id)
        assertEquals(4, workout.exercises.size)
        assertTrue(fixture.getJSONArray("exercises").let { exercises ->
            (0 until exercises.length()).all { exercises.getJSONObject(it).getString("exerciseName").isNotBlank() }
        })

        val bench = workout.exercises[0]
        assertEquals("Dumbbell Bench Press", fixture.getJSONArray("exercises").getJSONObject(0).getString("exerciseName"))
        assertEquals(3, bench.sets.size)
        val left = bench.sets[1]
        val right = bench.sets[2]
        assertEquals(SetSide.LEFT, left.side)
        assertEquals(SetSide.RIGHT, right.side)
        assertNull(left.pairId)
        assertEquals(left.id, right.pairId)
        assertEquals(left.kind, right.kind)
        assertEquals(left.warmup, right.warmup)
        assertEquals(32.5, left.weightKg!!, 0.0)
        assertEquals(32.5, right.weightKg!!, 0.0)
        assertEquals(8, left.reps)
        assertEquals(7, right.reps)
        assertTrue(bench.lastNoteDismissed)
        assertEquals(listOf("set-bench-1-left", "set-bench-1-right"), bench.reviewedEffortSetIds.toList())

        val row = workout.exercises[1]
        assertEquals(SetKind.MYO, row.sets[0].kind)
        assertNull(row.sets[0].segmentOf)
        assertEquals(row.sets[0].id, row.sets[1].segmentOf)
        assertEquals(SetKind.MYO, row.sets[1].kind)

        val pullup = workout.exercises[2].sets.single()
        assertNull(pullup.weightKg)
        assertEquals(22.5, pullup.assistanceKg!!, 0.0)
        assertEquals(6, pullup.reps)

        val run = workout.exercises[3].sets.single()
        assertNull(run.reps)
        assertNull(run.rir)
        assertEquals(600.5, run.durationSeconds!!, 0.0)
        assertEquals(1234.56, run.distanceMeters!!, 0.0)

        val roundTrip = DataCodec.workoutDocument(workout)
        assertJsonEquivalent(fixture, roundTrip, "$")

        val decodedAgain = DataCodec.decodeHistory(JSONArray().put(roundTrip).toString()).single()
        assertEquals(workout, decodedAgain)
        assertEquals(roundTrip.toString(), DataCodec.workoutDocument(decodedAgain).toString())
        assertJsonEquivalent(fixture, DataCodec.workoutDocument(decodedAgain), "$")
    }

    private fun assertJsonEquivalent(expected: Any?, actual: Any?, path: String) {
        when (expected) {
            is JSONObject -> {
                assertTrue("$path should be an object", actual is JSONObject)
                actual as JSONObject
                val expectedKeys = expected.keys().asSequence().toSet()
                val actualKeys = actual.keys().asSequence().toSet()
                assertEquals("$path keys", expectedKeys, actualKeys)
                for (key in expectedKeys) {
                    assertJsonEquivalent(expected.get(key), actual.get(key), "$path.$key")
                }
            }
            is JSONArray -> {
                assertTrue("$path should be an array", actual is JSONArray)
                actual as JSONArray
                assertEquals("$path length", expected.length(), actual.length())
                for (index in 0 until expected.length()) {
                    assertJsonEquivalent(expected.get(index), actual.get(index), "$path[$index]")
                }
            }
            JSONObject.NULL -> assertTrue("$path should be null but was $actual", actual == null || actual == JSONObject.NULL)
            is Number -> {
                assertTrue("$path should be a number", actual is Number)
                assertEquals("$path number", expected.toDouble(), (actual as Number).toDouble(), 0.0)
            }
            is Boolean -> assertEquals(path, expected, actual as Boolean?)
            is String -> assertEquals(path, expected, actual as String?)
            null -> assertTrue("$path should be null but was $actual", actual == null || actual == JSONObject.NULL)
            else -> assertEquals(path, expected, actual)
        }
    }
}
