package org.openfactor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The workout was logged in ten minutes at the end of an hour: the time is put right from the finished page, and from Edit workout. */
@RunWith(AndroidJUnit4::class)
class WorkoutTimeJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun wait(what: SemanticsMatcher) = compose.waitUntil(15_000) {
        runCatching { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
    private fun described(text: String) = hasContentDescription(text, substring = true)

    @Test fun aForgottenStartIsPutRightAndCanBeUndone() {
        val store = WorkoutStore(context)
        val before = store.load()
        var scenario: ActivityScenario<MainActivity>? = null
        try {
            val catalog = context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) }
            fun yesterday(hour: Int, minute: Int) = LocalDate.now().minusDays(1).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val saved = Workout(id = "late", name = "Push day", startedAt = yesterday(18, 0), finishedAt = yesterday(18, 10), exercises = listOf(
                SessionExercise(exerciseId = catalog.first().id, sets = listOf(LoggedSet(weightKg = 60.0, reps = 8, completed = true)))))
            store.save(AppData(history = listOf(saved), onboarding = OnboardingState(completed = true)))
            fun times() = store.load().history.single().let { it.startedAt to it.finishedAt }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            wait(described("Workout history"))
            compose.onNodeWithContentDescription("Workout history").performClick()
            wait(described("Open Push day"))
            compose.onNode(described("Open Push day")).performClick()
            wait(described("Date and time, Yesterday, 6:00 PM"))

            // Three hours, until 6:55 PM, are as wide as the page less the margin at its end.
            compose.onNode(described("Date and time")).performClick()
            wait(hasTestTag("workout-timeline"))
            compose.onNodeWithTag("workout-timeline").performScrollTo().performTouchInput {
                val hour = (width - 18.dp.toPx()) / 3
                down(Offset(hour * 125 / 60 - 4.dp.toPx(), 40.dp.toPx()))
                repeat(20) { moveBy(Offset(-hour / 20, 0f)) }
                up()
            }
            wait(described("Duration: 1 h 10 min"))
            assertEquals("nothing changes before Save", saved.startedAt to saved.finishedAt, times())
            compose.onNodeWithText("Save").performScrollTo().performClick()
            wait(described("Date and time, Yesterday, 5:00 PM"))
            compose.waitUntil(5_000) { times() == yesterday(17, 0) to yesterday(18, 10) }
            compose.onNodeWithText("Undo").performClick()
            wait(described("Date and time, Yesterday, 6:00 PM"))
            assertEquals(saved, store.load().history.single())

            // The same page from Edit workout, with a time from the clock.
            compose.onNodeWithContentDescription("Edit workout").performClick()
            wait(described("Date and time, Yesterday, 6:00 PM · 10 min"))
            compose.onNodeWithText("Save").assertDoesNotExist()
            compose.onNode(described("Date and time")).performClick()
            wait(described("Started, 6:00 PM"))
            compose.onNode(described("Started, 6:00 PM")).performScrollTo().performClick()
            wait(hasText("AM"))
            compose.onNodeWithText("AM").performClick()
            compose.onNodeWithText("Set time").performClick()
            wait(described("Started, 6:00 AM"))
            compose.onNodeWithText("Done").performScrollTo().performClick()
            wait(described("Date and time, Yesterday, 6:00 AM · 12 h 10 min"))
            assertEquals(saved, store.load().history.single())
            compose.onNodeWithText("Save").performClick()
            wait(hasText("Workout complete"))
            assertEquals(saved.copy(startedAt = yesterday(6, 0)), store.load().history.single())
        } finally { scenario?.close(); store.save(before) }
    }
}
