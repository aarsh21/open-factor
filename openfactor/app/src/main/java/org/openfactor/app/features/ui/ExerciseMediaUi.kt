package org.openfactor.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** Compact previews fill their rounded frame; full demonstration media keeps its natural aspect. */
@Composable
fun ExerciseImage(
    exercise: Exercise,
    modifier: Modifier = Modifier,
    frame: Int = 0,
    contentScale: androidx.compose.ui.layout.ContentScale = androidx.compose.ui.layout.ContentScale.Crop,
) {
    val path = exercise.frames.getOrNull(frame.coerceIn(0, exercise.frames.lastIndex.coerceAtLeast(0)))
    var failed by remember(path) { mutableStateOf(false) }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(
            if (path?.startsWith("previews/") == true && !failed) Color.White else OF.elevated
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (path != null) AsyncImage(
            model = "file:///android_asset/$path",
            contentDescription = exercise.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = contentScale,
            onSuccess = { failed = false },
            onError = { failed = true },
        )
        if (path == null || failed)
            Icon(Icons.Rounded.FitnessCenter, "Exercise image unavailable", Modifier.size(28.dp), tint = OF.muted)
    }
}

/** Themed muscle art per asset path; an empty array records a missing asset. Tiles repeat across screens. */
private val muscleArt = object : android.util.LruCache<String, ByteArray>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ByteArray) = maxOf(1, value.size)
}

private fun readMuscleArt(context: android.content.Context, asset: String): ByteArray = runCatching {
    context.assets.open(asset).bufferedReader().use { it.readText() }
        .replace("#EEEEEE", "#555555")
        .replace("#DCDCDC", "#3A3A3A")
        .toByteArray()
}.getOrDefault(ByteArray(0))

@Composable
fun MuscleImage(muscle: String, modifier: Modifier = Modifier, figure: String = "male") {
    val asset = "reference/muscle_groups/$figure/${muscle.lowercase().replace(' ', '_')}.svg"
    val context = LocalContext.current
    // Asset reads and recoloring stay off the main thread; the tile keeps its size while art loads.
    val art by produceState(muscleArt.get(asset), asset) {
        value = muscleArt.get(asset) ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            readMuscleArt(context, asset)
        }.also { muscleArt.put(asset, it) }
    }
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(OF.elevated),
        contentAlignment = Alignment.Center,
    ) {
        val bytes = art
        when {
            bytes == null -> Unit // Loading: the empty tile already holds the final size.
            bytes.isNotEmpty() -> {
                val themed = remember(bytes) { java.nio.ByteBuffer.wrap(bytes) }
                AsyncImage(themed, muscle, Modifier.fillMaxSize())
            }
            else -> Icon(Icons.Rounded.AccessibilityNew, null, Modifier.size(40.dp), tint = OF.muted)
        }
    }
}
