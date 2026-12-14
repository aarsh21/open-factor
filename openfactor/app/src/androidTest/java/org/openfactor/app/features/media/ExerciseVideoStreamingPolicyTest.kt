package org.openfactor.app

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A clip that is neither bundled nor cached never opens a player under Tap to play. No network is used. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class ExerciseVideoStreamingPolicyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun hasPlayer(): Boolean {
        var found = false
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            fun search(view: View): Boolean = view is PlayerView && view.player != null ||
                (view is ViewGroup && (0 until view.childCount).any { search(view.getChildAt(it)) })
            found = search(compose.activity.window.decorView)
        }
        return found
    }

    @Test fun tapToPlayHoldsANetworkClipBehindAClearTapState() {
        val id = "00000000000000000000000000000002"
        val exercise = Exercise(id, "Streaming policy fixture", "Other", "Other",
            frames = listOf("reference/previews/missing.svg"), clips = listOf("reference/videos/${id}_a.mp4"))
        compose.setContent {
            OpenFactorTheme {
                Box(Modifier.width(280.dp)) { ExerciseMedia(exercise, streaming = VideoStreaming.TAP_TO_PLAY) }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Tap to stream video").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Play exercise video").assertIsDisplayed()
        compose.onNodeWithText("Tap to stream video").assertIsDisplayed()
        compose.waitForIdle()
        assertFalse(hasPlayer())
    }
}
