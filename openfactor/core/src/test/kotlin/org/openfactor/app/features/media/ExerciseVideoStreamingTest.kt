package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class ExerciseVideoStreamingTest {
    @Test fun localClipsAlwaysAutoplayWhateverThePolicyOrNetwork() {
        VideoStreaming.entries.forEach { policy ->
            assertTrue(exerciseVideoAutoplayAllowed(policy, locallyAvailable = true, unmetered = false))
        }
    }

    @Test fun networkClipsFollowThePolicy() {
        assertTrue(exerciseVideoAutoplayAllowed(VideoStreaming.ALWAYS, locallyAvailable = false, unmetered = false))
        assertTrue(exerciseVideoAutoplayAllowed(VideoStreaming.UNMETERED_ONLY, locallyAvailable = false, unmetered = true))
        assertFalse(exerciseVideoAutoplayAllowed(VideoStreaming.UNMETERED_ONLY, locallyAvailable = false, unmetered = false))
        assertFalse(exerciseVideoAutoplayAllowed(VideoStreaming.TAP_TO_PLAY, locallyAvailable = false, unmetered = true))
        assertTrue(exerciseVideoAutoplayAllowed(VideoStreaming.FAST_UNMETERED, locallyAvailable = false, unmetered = true))
        assertFalse(exerciseVideoAutoplayAllowed(VideoStreaming.FAST_UNMETERED, locallyAvailable = false, unmetered = false))
    }

    @Test fun theDefaultIsUnmeteredOnlyAndUnknownNamesFallBackToIt() {
        assertEquals(VideoStreaming.UNMETERED_ONLY, VideoStreaming.DEFAULT)
        assertEquals(VideoStreaming.DEFAULT, Preferences().videoStreaming)
        assertEquals(VideoStreaming.DEFAULT, VideoStreaming.fromName(null))
        assertEquals(VideoStreaming.DEFAULT, VideoStreaming.fromName("SOMETIMES"))
        VideoStreaming.entries.forEach { assertEquals(it, VideoStreaming.fromName(it.name)) }
    }

    @Test fun aRefusedPolicyHoldsPlaybackUntilATapAndShowsTheTapState() {
        val held = ExercisePlaybackState(autoplay = false).foreground()
        assertFalse(held.shouldLoad)
        assertTrue(held.awaitingTap)
        val tapped = held.play()
        assertTrue(tapped.shouldPlay)
        assertFalse(tapped.awaitingTap)
        // A deliberate start survives a trip to the background and a repeated refusal.
        val returned = tapped.background().foreground().allowAutoplay(false)
        assertTrue(returned.shouldPlay)
    }

    @Test fun theAsyncVerdictStartsAVisibleGuideOnlyWhenAllowed() {
        val waiting = ExercisePlaybackState(autoplay = false).foreground()
        assertTrue(waiting.allowAutoplay(true).shouldPlay)
        assertFalse(waiting.allowAutoplay(false).shouldLoad)
        // Never while hidden, paused or failed.
        assertFalse(ExercisePlaybackState(autoplay = false).allowAutoplay(true).shouldLoad)
        assertFalse(waiting.pause().allowAutoplay(true).shouldPlay)
        assertFalse(waiting.fail().allowAutoplay(true).shouldLoad)
    }

    @Test fun aRefusalStopsAnAutomaticStartButKeepsTheManualPauseState() {
        val autoplaying = ExercisePlaybackState().foreground()
        assertTrue(autoplaying.shouldPlay)
        val refused = autoplaying.allowAutoplay(false)
        assertFalse(refused.shouldLoad)
        assertTrue(refused.awaitingTap)
        val paused = autoplaying.pause().allowAutoplay(false)
        assertFalse(paused.awaitingTap)
    }

    @Test fun cameraSelectionUnderARefusedPolicyWaitsForATap() {
        val held = ExercisePlaybackState(autoplay = false).foreground()
        assertFalse(held.selectCamera(true).shouldLoad)
        assertTrue(held.play().selectCamera(true).shouldPlay)
    }
}
