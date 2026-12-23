package org.openfactor.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    private val text = File("src/main/assets/whats-new.json").readText()
    private val notes = ReleaseNotes.parse(text)

    @Test fun theNewestEntryIsThisVersion() {
        assertEquals("Add this version to the top of whats-new.json", BuildConfig.VERSION_NAME, notes.first().version.toString())
        assertEquals("every entry can be read", Regex("\"version\"").findAll(text).count(), notes.size)
        assertEquals(notes.size, notes.map { it.version }.distinct().size)
    }

    @Test fun changesAreShortEnoughToBeRead() = notes.forEach { release ->
        assertTrue("${release.version}", release.changes.size in 1..6)
        release.changes.forEach {
            assertTrue(it.title, it.title.length in 3..32 && !it.title.endsWith("."))
            assertTrue(it.text, it.text.length <= 90)
        }
    }
}
