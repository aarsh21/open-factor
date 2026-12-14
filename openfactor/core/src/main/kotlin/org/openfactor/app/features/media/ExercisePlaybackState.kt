package org.openfactor.app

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
    val shouldLoad: Boolean get() = foreground && requested && !failed
    val shouldPlay: Boolean get() = shouldLoad && !pausedByUser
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
