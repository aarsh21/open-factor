package org.openfactor.app

enum class GuidePlayback { BACKGROUND, FAILED, WAITING_FOR_TAP, UNLOADED, PAUSED, PLAYING }

/**
 * Playback intent is independent of asynchronous source/decoder readiness. [autoplay] is the streaming policy's
 * verdict for the visible clips; without it, only a deliberate Play ([startedByUser]) may load them.
 */
data class ExercisePlaybackState(
    val foreground: Boolean = false,
    val requested: Boolean = true,
    val pausedByUser: Boolean = false,
    val failed: Boolean = false,
    val autoplay: Boolean = true,
    val startedByUser: Boolean = false,
) {
    private val mayStart: Boolean get() = autoplay || startedByUser
    val phase: GuidePlayback get() = when {
        !foreground -> GuidePlayback.BACKGROUND
        failed -> GuidePlayback.FAILED
        awaitingTap -> GuidePlayback.WAITING_FOR_TAP
        !requested -> GuidePlayback.UNLOADED
        pausedByUser -> GuidePlayback.PAUSED
        else -> GuidePlayback.PLAYING
    }
    val shouldLoad: Boolean get() = phase == GuidePlayback.PLAYING || phase == GuidePlayback.PAUSED
    val shouldPlay: Boolean get() = phase == GuidePlayback.PLAYING
    /** The policy, not the lifter, is holding playback: show an explicit tap-to-play state. */
    val awaitingTap: Boolean get() = !mayStart && !pausedByUser && !failed

    fun foreground() = copy(foreground = true, requested = mayStart && !pausedByUser && !failed)
    fun background() = copy(foreground = false, requested = false)
    fun pause() = copy(pausedByUser = true)
    fun play() = copy(requested = true, pausedByUser = false, failed = false, startedByUser = true)
    fun fail() = copy(requested = false, failed = true)
    fun selectCamera(hasVideo: Boolean) = copy(requested = hasVideo && mayStart, failed = false)

    /** The policy verdict arrives asynchronously; a refusal never stops a clip the lifter started. */
    fun allowAutoplay(allowed: Boolean) = copy(
        autoplay = allowed,
        requested = if (allowed) requested || (foreground && !pausedByUser && !failed) else requested && startedByUser,
    )
}
