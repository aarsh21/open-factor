package org.openfactor.app

import java.io.StringReader
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InteractionOwnershipTest {
    @Test fun pickerCanRetryRejectionAndNeverDeliversTwice() {
        val selection = PickerSelection()
        val delivered = mutableListOf<String>()
        selection.accept("old") { false }
        selection.accept("chosen") { id ->
            selection.accept("reentrant") { delivered.add(it) }
            delivered.add(id)
        }
        selection.accept("second") { delivered.add(it) }
        assertEquals(listOf("chosen"), delivered)
    }

    @Test fun everyDiscardRequiresANewUninterruptedHold() {
        val hold = DiscardHold()
        hold.press()
        assertFalse(hold.tick(899))
        hold.release()
        assertFalse(hold.tick(1100))
        hold.press()
        assertTrue(hold.tick(900))
        assertFalse(hold.tick(1200))
        hold.release()
        hold.press()
        assertFalse(hold.tick(10))
    }

    @Test fun scanVotesCannotBridgeAClockReversalOrTheLastAcceptance() {
        val votes = ScanVotes()
        val code = "8901058000290"
        assertFalse(votes.agreed(code, 1000))
        assertFalse(votes.agreed(code, 999))
        assertTrue(votes.agreed(code, 1020))
        assertFalse(votes.agreed(code, 1040))
        assertFalse(votes.agreed(code, 2240))
    }

    @Test fun providerPagesFinishOrRejectACycle() = runBlocking {
        val seen = mutableListOf<String?>()
        readProviderPages { token -> seen.add(token); if (token == null) "next" else null }
        assertEquals(listOf(null, "next"), seen)
        val tokens = listOf("one", "two", "one", null).iterator()
        val failure = runCatching { readProviderPages { tokens.next() } }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
    }

    @Test fun recreationAfterMidnightPicksTodayAndPreservesTheWindow() {
        val day = LocalDate.of(2026, 12, 1)
        val window = StepWindow(day, 30, day.minusDays(2))
        assertEquals(window, window.on(day))
        assertEquals(StepWindow(day.plusDays(1), 30), window.on(day.plusDays(1)))
        assertEquals(StepWindow(day), StepWindow(day, 7, day.minusDays(7)).on(day))
    }

    @Test fun aBatchRetryDoesNotMutateOrReorderTheSavedOperations() {
        val batch = JSONArray().put(JSONObject().put("id", "first")).put(JSONObject().put("id", "next"))
        val single = UploadMode.SINGLE.select(batch)
        assertEquals(1, single.length())
        assertEquals("first", single.getJSONObject(0).getString("id"))
        assertEquals(2, UploadMode.BATCH.select(batch).length())
        assertEquals(DownloadStep.CURRENT, downloadStep(4, 4, false, 0))
        assertEquals(DownloadStep.LAST_PAGE, downloadStep(4, 5, false, 0))
        assertEquals(DownloadStep.CONTINUE, downloadStep(4, 5, true, 1))
        assertThrows(IllegalArgumentException::class.java) { downloadStep(5, 5, true, 0) }
        assertThrows(IllegalArgumentException::class.java) { downloadStep(5, 4, false, 0) }
    }

    @Test fun splitEscapesCannotBypassTheTokenLimit() {
        val text = JSONObject().put("note", "a" + 92.toChar() + 34.toChar() + "b").toString()
        val reader = BoundedJsonText(StringReader(text + " " + "1".repeat(1025)))
        val buffer = CharArray(1)
        repeat(text.length + 1 + 1024) { assertEquals(1, reader.read(buffer, 0, 1)) }
        assertThrows(IllegalArgumentException::class.java) { reader.read(buffer, 0, 1) }
    }
}
