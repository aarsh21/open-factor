package org.openfactor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val instructionCache = android.util.LruCache<String, String>(48)

/** Bundled instructions are assets: read them on a worker, once per path, instead of during composition. */
internal suspend fun loadExerciseInstructions(context: android.content.Context, e: Exercise): String {
    if (!e.instructions.startsWith("reference/")) return e.instructions
    instructionCache.get(e.instructions)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching { context.assets.open(e.instructions).bufferedReader().use { it.readText() } }.getOrDefault("")
    }.also { instructionCache.put(e.instructions, it) }
}

/** Null only while a not-yet-cached asset is being read. */
@Composable
internal fun rememberExerciseInstructions(e: Exercise): String? {
    val context = LocalContext.current
    val immediate = if (e.instructions.startsWith("reference/")) instructionCache.get(e.instructions) else e.instructions
    return produceState(immediate, e.id, e.instructions) { value = loadExerciseInstructions(context, e) }.value
}
