package org.openfactor.app

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One touch asks, reads and saves, and every way it can go wrong leaves a way to try again. */
class HealthReadingTest {
    private val weight = HealthPermission.getReadPermission(WeightRecord::class)
    private val steps = HealthPermission.getReadPermission(StepsRecord::class)
    private val today = LocalDate.of(2026, 12, 22)
    private val readings = HealthConnectSyncData(
        listOf(ScaleWeightRecord(id = "healthconnect:a", date = today, weightKg = 72.6, healthConnectOrigin = "scale")),
        HealthConnectSyncState(lastSyncedAtMillis = 100, firstDate = today.minusDays(29), lastDate = today, weightReadings = 1, weightAccess = true),
    )

    private inner class Phone(
        var provider: HealthConnectAvailability = HealthConnectAvailability.AVAILABLE,
        var grants: Set<String> = emptySet(),
        var result: HealthConnectResult<HealthConnectSyncData> = HealthConnectResult.Success(readings),
        var screensOpen: Boolean = true,
        visit: HealthVisit = HealthVisit(),
    ) {
        val opened = mutableListOf<String>()
        var saved = AppData()
        var full = false
        val reading = HealthReading(
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), { provider }, { HealthConnectResult.Success(grants) }, { result },
            { if (full) throw IOException("Disk full") else saved = saved.withHealthConnectSync(it) },
            HealthScreens({ opened += "question"; assertEquals(healthConnectReadPermissions, it); screensOpen }, { opened += "settings"; screensOpen }, { opened += "store"; screensOpen }),
            visit,
        ).also { it.resume() }

        fun answer(vararg granted: String) { grants = grants + granted; reading.answered(grants); reading.resume() }
    }

    @Test fun oneTouchAsksReadsAndSaves() {
        val phone = Phone()
        phone.reading.connect()
        assertTrue(phone.reading.waiting)
        phone.reading.connect()
        assertEquals("a second touch does not ask twice", listOf("question"), phone.opened)
        phone.answer(weight, steps)
        assertEquals(72.6, phone.saved.scaleWeights.single().weightKg, 0.0)
        assertTrue(phone.reading.synced && !phone.reading.pending)
        assertNull(phone.reading.problem)
    }

    @Test fun beingAllowedIsNotBeingConnectedUntilItIsSaved() {
        val phone = Phone().apply { full = true }
        phone.reading.connect()
        phone.answer(weight)
        assertEquals(ReadingProblem.NOT_SAVED, phone.reading.problem)
        assertFalse(phone.reading.synced)
        assertNull(phone.saved.healthConnect.lastSyncedAtMillis)
        phone.full = false
        phone.reading.connect()
        assertTrue("the retry needs no second consent", phone.reading.synced && phone.opened == listOf("question"))
    }

    @Test fun aRefusalCanBeTriedAgainAndThenOpensAndroidsSettings() {
        val phone = Phone()
        repeat(2) { phone.reading.connect(); phone.answer(); assertEquals(ReadingProblem.NOT_ALLOWED, phone.reading.problem) }
        phone.reading.connect()
        assertEquals("Android no longer shows the question", listOf("question", "question", "settings"), phone.opened)
        assertEquals("nothing is read without access", AppData(), phone.saved)
        phone.grants = setOf(steps)
        phone.reading.resume()
        assertTrue("access given in settings connects on return", phone.reading.synced)
    }

    @Test fun theRestCanBeAskedForAfterAPartOfItWasAllowed() {
        val phone = Phone()
        phone.reading.connect()
        phone.answer(steps)
        assertTrue(phone.reading.synced)
        phone.reading.ask()
        assertEquals(listOf("question", "question"), phone.opened)
        phone.answer(weight)
        assertEquals(setOf(weight, steps), phone.reading.grants)
        assertTrue(phone.reading.synced)
    }

    @Test fun everyFailureSaysWhatHappenedAndKeepsWhatWasThere() {
        val failures = mapOf(
            HealthConnectResult.Failed to ReadingProblem.FAILED,
            HealthConnectResult.PermissionRevoked to ReadingProblem.ACCESS_CHANGED,
            HealthConnectResult.PermissionRequired(setOf(weight)) to ReadingProblem.NOT_ALLOWED,
            HealthConnectResult.ProviderUnavailable(HealthConnectAvailability.UPDATE_REQUIRED) to ReadingProblem.UNAVAILABLE,
        )
        for ((result, problem) in failures) {
            val phone = Phone(grants = setOf(weight), result = result)
            phone.reading.connect()
            assertEquals(problem, phone.reading.problem)
            assertFalse(phone.reading.busy || phone.reading.synced)
            assertEquals(AppData(), phone.saved)
        }
        val closed = Phone(screensOpen = false)
        closed.reading.connect()
        assertEquals(ReadingProblem.NO_ACCESS_SCREEN, closed.reading.problem)
        assertFalse("a question that never opened is not waited for", closed.reading.waiting)
    }

    @Test fun aMissingProviderLeadsToTheStoreAndIsNoticedOnReturn() {
        val phone = Phone(provider = HealthConnectAvailability.UPDATE_REQUIRED)
        phone.reading.connect()
        assertEquals(listOf("store"), phone.opened)
        phone.screensOpen = false
        phone.reading.connect()
        assertEquals(ReadingProblem.NO_STORE, phone.reading.problem)
        phone.screensOpen = true
        phone.provider = HealthConnectAvailability.AVAILABLE
        phone.reading.resume()
        assertNull("installed by now", phone.reading.problem)
        phone.reading.connect()
        assertEquals(listOf("store", "store", "question"), phone.opened)
        val none = Phone(provider = HealthConnectAvailability.UNAVAILABLE)
        none.reading.connect()
        assertTrue(none.opened.isEmpty())
    }

    @Test fun anAnswerThatArrivesAfterTheAppWasClosedStillConnects() {
        val visit = HealthVisit()
        Phone(visit = visit).reading.connect()
        val reopened = Phone(visit = visit)
        assertTrue(reopened.reading.waiting)
        reopened.answer(weight)
        assertTrue(reopened.reading.synced && !reopened.reading.waiting)
    }

    @Test fun theHeadlineIsWhatWasReallyRead() {
        fun data(state: HealthConnectSyncState, vararg weights: ScaleWeightRecord) = AppData(scaleWeights = weights.toList(), healthConnect = state)
        val all = readings.state.copy(stepsAccess = true, dailySteps = listOf(HealthConnectStepDay(today.minusDays(1), 8210)))
        val scale = readings.weights.single()
        assertEquals(HealthHeadline("72.6", "kg") to "8,210 steps yesterday", data(all, scale).broughtBy(false, today))
        assertEquals("160.1", data(all, scale).broughtBy(true, today).first.number)
        assertEquals("Weighed today. Steps are off.", data(readings.state, scale).broughtBy(false, today).second)
        val stepsOnly = all.copy(weightAccess = false, weightReadings = 0)
        assertEquals("a weight that is no longer read is not shown", HealthHeadline("8,210", "steps") to "Yesterday. Weight is off.", data(stepsOnly, scale).broughtBy(false, today))
        assertEquals(HealthHeadline("Connected", "") to "Nothing from the last 30 days", data(all.copy(weightReadings = 0, dailySteps = emptyList())).broughtBy(false, today))
        val typed = ScaleWeightRecord(date = today, weightKg = 90.0)
        assertEquals("a typed weight did not come from Health Connect", "8,210", data(all, typed).broughtBy(false, today).first.number)
    }

    @Test fun theWeekKeepsUnknownDaysApartFromZero() {
        val week = readings.state.copy(stepsAccess = true, dailySteps = listOf(HealthConnectStepDay(today, 0), HealthConnectStepDay(today.minusDays(2), 5000), HealthConnectStepDay(today.minusDays(3), 10_000)))
        assertEquals(listOf(null, null, null, 1f, .5f, null, 0f), week.stepHistory(today, 7).days.againstTheBest())
        assertTrue(readings.state.stepHistory(today, 7).days.againstTheBest().isEmpty())
    }

    @Test fun latePermissionCallbacksDoNotStartAnotherRead() {
        val phone = Phone()
        phone.reading.connect()
        phone.answer(weight)
        phone.full = true
        phone.reading.answered(emptySet())
        phone.reading.answered(setOf(weight))
        assertTrue(phone.reading.synced)
        assertNull(phone.reading.problem)
    }
}
