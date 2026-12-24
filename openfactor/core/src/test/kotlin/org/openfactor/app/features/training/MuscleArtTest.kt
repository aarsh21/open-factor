package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MuscleArtTest {
    private val drawing = """<svg><rect fill="#EEEEEE"/><path d="M0 0" fill="#EEEEEE"/>""" +
        """<path id="body" fill="#DCDCDC"/><path id="chest" fill="#EEEEEE" stroke="#EEEEEE"/>""" +
        """<path fill="#EEEEEE" id="upperBack"/><g><path id="chest" fill="#EEEEEE"/></g></svg>"""

    /** What the app did before: search the whole drawing again for every picture. */
    private fun searched(color: (String) -> String?) =
        Regex("<path\\b[^>]*>").replace(drawing.replace("#DCDCDC", "#353535").replace("#EEEEEE", "#555555")) { path ->
            val muscle = Regex("id=\"([^\"]+)\"").find(path.value)?.groupValues?.get(1)
            muscle?.let(color)?.let { path.value.replace("#555555", it) } ?: path.value
        }

    @Test fun oneDividedDrawingGivesTheSamePictureForEveryWorkout() {
        val art = MuscleArt(drawing)
        listOf<Map<String, String>>(
            emptyMap(), mapOf("chest" to "#FF0000"), mapOf("upperBack" to "#00FF00", "chest" to "#0000FF"),
            mapOf("body" to "#FF0000"), mapOf("calves" to "#FF0000"), emptyMap(),
        ).forEach { colors -> assertEquals(searched(colors::get), art.colored(colors::get)) }
    }

    @Test fun aDrawingWithoutMusclesIsLeftAlone() =
        assertEquals("<svg/>", MuscleArt("<svg/>").colored { "#FF0000" })
}
