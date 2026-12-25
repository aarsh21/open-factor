package org.openfactor.app

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncApiTest {
    @Test
    fun partialRepsAreLeftOutForAServerThatWouldRefuseThem() {
        val sent = JSONArray("""[{"opId":"a","id":"w","baseVersion":0,"workout":{"exercises":[{"sets":[{"id":"s","reps":8,"partialReps":3}]}]}},{"opId":"b","id":"x","baseVersion":2,"workout":null}]""")
        val before = sent.toString()
        val stripped = sent.withoutPartialReps()
        val set = stripped.getJSONObject(0).getJSONObject("workout").getJSONArray("exercises").getJSONObject(0).getJSONArray("sets").getJSONObject(0)
        assertTrue(!set.has("partialReps") && set.getInt("reps") == 8)
        assertTrue(stripped.getJSONObject(1).isNull("workout"))
        assertEquals("the queued operation keeps them", before, sent.toString())
    }

    @Test
    fun serverAddressNormalizationAcceptsHttpsOriginsOnly() {
        assertEquals("https://sync.example.com", normalizeSyncServer("https://sync.example.com"))
        assertEquals("https://sync.example.com", normalizeSyncServer("  HTTPS://Sync.Example.COM/  "))
        assertEquals("https://sync.example.com", normalizeSyncServer("https://sync.example.com:443/"))
        assertEquals("https://sync.example.com:8443", normalizeSyncServer("https://sync.example.com:8443"))
        assertEquals("https://127.0.0.1:8443", normalizeSyncServer("https://127.0.0.1:8443/"))
    }

    @Test
    fun serverAddressNormalizationRejectsUnsafeInputs() {
        val invalid = listOf(
            "",
            "   ",
            "sync.example.com",
            "http://sync.example.com",
            "ftp://sync.example.com",
            "https://user:pass@sync.example.com",
            "https://user@sync.example.com",
            "https://@sync.example.com",
            "https://sync.example.com/path",
            "https://sync.example.com/?x=1",
            "https://sync.example.com/#frag",
            "https://sync.example.com:0",
            "https://sync.example.com:70000",
            "https://sync.example.com:",
            "https://sync example.com",
            "https://sync.example.com\n:443",
            "https://[bad",
            "https://:443",
        )
        for (input in invalid) {
            try {
                normalizeSyncServer(input)
                fail("Expected rejection for $input")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun apiRejectsBadServerTokenAndParametersBeforeNetworking() {
        assertThrows(IllegalArgumentException::class.java) { SyncApi("http://example.com") }
        assertThrows(IllegalArgumentException::class.java) { SyncApi("https://example.com", "bad\nheader") }
        val api = SyncApi("https://example.com/")
        assertEquals("https://example.com", api.server)
        assertThrows(IllegalArgumentException::class.java) { api.login("", "pw", "device") }
        assertThrows(IllegalArgumentException::class.java) { api.login("user", "", "device") }
        assertThrows(IllegalArgumentException::class.java) { api.login("user", "pw", "") }
        assertThrows(IllegalArgumentException::class.java) { api.revoke("") }
        assertThrows(IllegalArgumentException::class.java) { api.revoke("..") }
        assertThrows(IllegalArgumentException::class.java) { api.push("", JSONArray()) }
        assertThrows(IllegalArgumentException::class.java) { api.push("g", JSONArray().apply { repeat(33) { put(it) } }) }
        assertThrows(IllegalArgumentException::class.java) { api.pull("", 0, 16) }
        assertThrows(IllegalArgumentException::class.java) { api.pull("g", -1, 16) }
        assertThrows(IllegalArgumentException::class.java) { api.pull("g", 0, 0) }
    }

    @Test
    fun httpFailureIsAnIoSafeExceptionWithStatus() {
        val error = SyncHttpException(409)
        assertTrue(error is java.io.IOException)
        assertEquals(409, error.status)
        assertEquals("HTTP 409", error.message)
    }

    private fun assertThrows(type: Class<out Throwable>, block: () -> Unit) {
        try {
            block()
        } catch (failure: Throwable) {
            if (type.isInstance(failure)) return
            throw failure
        }
        fail("Expected ${type.simpleName}")
    }
}
