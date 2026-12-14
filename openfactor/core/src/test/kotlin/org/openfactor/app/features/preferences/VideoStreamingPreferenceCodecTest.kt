package org.openfactor.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoStreamingPreferenceCodecTest {
    @Test fun everyChoiceRoundTripsThroughABackup() {
        VideoStreaming.entries.forEach { choice ->
            val data = AppData(preferences = Preferences(videoStreaming = choice, displayName = "Lifter"))
            val encoded = DataCodec.encode(data)
            assertEquals(choice.name, JSONObject(encoded).getJSONObject("preferences").getString("videoStreaming"))
            assertEquals(data, DataCodec.decode(encoded))
        }
    }

    @Test fun olderAndNewerBackupsGetTheConservativeDefaultWithoutLosingOtherPreferences() {
        val data = AppData(preferences = Preferences(videoStreaming = VideoStreaming.ALWAYS, keepAlive = true))
        val missing = JSONObject(DataCodec.encode(data)).apply { getJSONObject("preferences").remove("videoStreaming") }
        val legacy = DataCodec.decode(missing.toString())
        assertEquals(VideoStreaming.UNMETERED_ONLY, legacy.preferences.videoStreaming)
        assertTrue(legacy.preferences.keepAlive)
        val future = JSONObject(DataCodec.encode(data)).apply { getJSONObject("preferences").put("videoStreaming", "SATELLITE") }
        assertEquals(VideoStreaming.UNMETERED_ONLY, DataCodec.decode(future.toString()).preferences.videoStreaming)
    }
}
