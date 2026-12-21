package org.openfactor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@Composable
internal fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000L)
            value = System.currentTimeMillis()
        }
    }
    return now
}

internal fun dateOf(at: Long): String =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy"))

internal fun relativeTime(at: Long, now: Long, clock24Hour: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
    val minutes = (now - at) / 60_000L
    return when {
        minutes < 1 -> "Just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        else -> Instant.ofEpochMilli(at).atZone(zone)
            .format(DateTimeFormatter.ofPattern(if (clock24Hour) "d MMM, HH:mm" else "d MMM, h:mm a"))
    }
}
