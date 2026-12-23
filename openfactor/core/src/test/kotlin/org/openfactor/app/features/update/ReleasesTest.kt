package org.openfactor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasesTest {
    @Test fun versionsCompareAsNumbers() {
        val versions = listOf("0.9.0", "0.10.0", "0.10.12", "1.0.0").map { AppVersion.parse(it)!! }
        assertEquals(versions, versions.shuffled().sorted())
        listOf("", "1.0", "1.0.0-beta", "v1.0.0", "1.0.0.0", "99999.0.0").forEach { assertNull(it, AppVersion.parse(it)) }
    }

    @Test fun theNewestVersionIsReadFromWhereTheReleaseSendsUs() {
        assertEquals("0.19.0", AppUpdate.versionIn("https://github.com/aarsh21/open-factor/releases/download/v0.19.0/artifact.json").toString())
        assertNull(AppUpdate.versionIn("https://github.com/login"))
    }

    @Test fun anUpdateNeedsAnExactFile() {
        val version = AppVersion(0, 19, 0)
        val sha = "59e23aa0d785487aa812044a64e20cb2ca8a1ab9ba8f4034d78edd45145a4d2c"
        assertEquals(AppUpdate(version, 39874915, sha), AppUpdate.parse(version, """{"bytes":39874915,"sha256":"${sha.uppercase()}","mode":"static"}"""))
        listOf("", "{}", "<html>", """{"bytes":0,"sha256":"$sha"}""", """{"bytes":999999999999,"sha256":"$sha"}""", """{"bytes":10,"sha256":"abc"}""")
            .forEach { assertNull(it, AppUpdate.parse(version, it)) }
        val known = AppUpdate(version, 10, sha, listOf(Release(version, java.time.LocalDate.of(2026, 12, 23), listOf(Change("A", "b")))))
        assertEquals("kept for the next start of the app", known, AppUpdate.decode(known.encode()))
        assertNull(AppUpdate.decode("{}"))
        assertEquals("40 MB", 39874915L.megabytes())
    }

    @Test fun aVersionListedTwiceIsShownOnce() {
        val one = """{"version":"9.1.0","date":"2026-12-24","changes":[{"title":"First","text":""}]}"""
        assertEquals(listOf("First"), ReleaseNotes.parse("[$one,${one.replace("First", "Second")}]").map { it.changes.single().title })
    }

    @Test fun oneUnreadableVersionDoesNotLoseTheOthers() {
        val notes = ReleaseNotes.parse("""[{"version":"0.9.0","date":"2026-10-01","changes":[]},{"version":"x"},{"version":"0.10.0","date":"2026-11-01","changes":[{"title":"A","text":"b"}]}]""")
        assertEquals(listOf("0.10.0", "0.9.0"), notes.map { it.version.toString() })
        assertTrue(ReleaseNotes.parse("not found").isEmpty())
    }
}
