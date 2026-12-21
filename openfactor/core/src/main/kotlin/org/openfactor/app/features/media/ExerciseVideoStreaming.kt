package org.openfactor.app

/** When exercise demonstrations may start downloading without a tap. Bundled and cached clips always may. */
enum class VideoStreaming(val label: String, val description: String) {
    ALWAYS("Always", "Stream on any connection, including mobile data"),
    UNMETERED_ONLY("Unmetered networks only", "Stream automatically on Wi‑Fi or other unmetered networks"),
    TAP_TO_PLAY("Tap to play", "Only stream after tapping Play"),
    FAST_UNMETERED("Fast start on Wi‑Fi", "On unmetered networks, preload up to 256 KB per visible guide while browsing Exercises");

    companion object {
        val DEFAULT = UNMETERED_ONLY

        /** Unknown or missing stored values (older or newer backups) fall back to the conservative default. */
        fun fromName(name: String?): VideoStreaming = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Whether a demonstration may start without a tap. [locallyAvailable] means every clip is bundled or already
 * fully cached, so playing it downloads nothing; [unmetered] reflects the active network, false when offline.
 */
fun exerciseVideoAutoplayAllowed(policy: VideoStreaming, locallyAvailable: Boolean, unmetered: Boolean): Boolean =
    locallyAvailable || when (policy) {
        VideoStreaming.ALWAYS -> true
        VideoStreaming.UNMETERED_ONLY, VideoStreaming.FAST_UNMETERED -> unmetered
        VideoStreaming.TAP_TO_PLAY -> false
    }
