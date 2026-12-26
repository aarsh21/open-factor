package org.openfactor.app

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.content.IntentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The actual file granted to Android's share sheet, opened again with a different person's log. */
@RunWith(AndroidJUnit4::class)
class TemplateShareJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var store: WorkoutStore
    private lateinit var before: AppData
    private var activity: ActivityScenario<MainActivity>? = null
    private val bench = "19f5c6f170d8808bb424e98de4472a7e"
    private val hold = CustomExerciseDraft("Wall hold", SetMetric.DURATION, bodyPercent = "100",
        primary = listOf("Quads"), instructions = "Private instructions").toExercise(emptyList())
    private val sent = Routine(name = "Saturday strength", exerciseIds = listOf(bench, hold.id), prescriptions = listOf(
        TemplateExercise(bench, 4, 5, 8, 90, "Private note"), TemplateExercise(hold.id, 2, null, null, 0, warmupSets = 1)))

    @Before fun save() { store = WorkoutStore(context); before = store.load() }
    @After fun restore() { activity?.close(); store.save(before) }

    private fun await(text: String) = compose.waitUntil(15_000) {
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    private fun share(): Intent {
        store.save(AppData(onboarding = OnboardingState(completed = true), routines = listOf(sent), customExercises = listOf(hold)))
        activity = ActivityScenario.launch(MainActivity::class.java)
        await("Start workout")
        val manage = hasContentDescription("Manage ${sent.name}")
        compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(manage)
        compose.onNode(manage).performClick()
        compose.onNodeWithText("Share template").performClick()
        await("Share file")
        compose.onNodeWithText("Include template notes").assertIsOff()
        compose.onNodeWithText("Private note").assertDoesNotExist()
        var chosen: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                chosen = intent
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            compose.onNodeWithText("Share file").performClick()
            compose.waitUntil(15_000) { chosen != null }
        } finally { instrumentation.removeMonitor(monitor) }
        val send = IntentCompat.getParcelableExtra(chosen!!, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(TEMPLATE_MIME, send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        assertEquals(send.clipData!!.getItemAt(0).uri, IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        activity!!.close()
        activity = null
        return send
    }

    @Test fun messagingAndFileManagerAttachmentsResolveEvenWhenTheNameOrTypeIsLost() {
        fun opens(path: String, type: String?): Boolean {
            val uri = Uri.parse("content://com.whatsapp.provider.media/$path")
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).setPackage(context.packageName)
            return view.resolveActivity(context.packageManager)?.className == MainActivity::class.java.name
        }
        assertTrue(opens("item/123", TEMPLATE_MIME))
        assertTrue(opens("item/123", "application/octet-stream"))
        assertTrue(opens("files/Push.oftemplate", null))
        assertTrue(opens("files/Push.A.oftemplate", "application/x-unknown"))
        assertFalse(opens("files/Push.pdf", "application/pdf"))
        assertFalse(opens("item/123", "image/jpeg"))
        val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream").setPackage(context.packageName)
        assertNotNull(send.resolveActivity(context.packageManager))
    }

    @Test fun sharePreviewChooseDayAndUndoAcrossTwoLogs() {
        val send = share()
        val old = Routine(name = "Push", exerciseIds = listOf(bench))
        val week = TemplateSplit(name = "Gym week", days = listOf(old.id) + List(6) { null })
        store.save(AppData(onboarding = OnboardingState(completed = true), routines = listOf(old), templateSplits = listOf(week)))
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(send.clipData!!.getItemAt(0).uri, "application/octet-stream").setPackage(context.packageName)
        assertNotNull(view.resolveActivity(context.packageManager))
        activity = ActivityScenario.launch(view)
        await("Add to split")
        activity!!.recreate()
        await("Add to split")
        val original = store.load()
        assertEquals(listOf(old), original.routines)
        assertTrue(original.customExercises.isEmpty())
        compose.onNodeWithText("4 sets · 5–8 reps · 90s rest").assertExists()
        compose.onNodeWithText("Private note").assertDoesNotExist()
        // Reopen immediately in the running activity, first as a generic attachment, then with its original type.
        for (type in listOf("application/octet-stream", TEMPLATE_MIME)) {
            compose.onNodeWithContentDescription("Back").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Add to split").fetchSemanticsNodes().isEmpty() }
            await("Start workout")
            assertEquals(original, store.load())
            activity!!.onActivity { it.startActivity(Intent(send).setType(type).setPackage(context.packageName)) }
            await("Add to split")
        }
        compose.onNodeWithText("Add to split").performClick()
        await(week.name)
        compose.onAllNodesWithText(week.name).onLast().performClick()
        await("Add to day 2")
        compose.onNodeWithContentDescription("Day 3, Rest").performClick()
        compose.onNodeWithText("Add to day 3").performClick()
        await("Undo")
        val saved = store.load()
        val added = saved.routines.last()
        assertEquals(sent.name, added.name)
        assertNotEquals(sent.id, added.id)
        assertEquals(week.days.toMutableList().apply { set(2, added.id) }, saved.templateSplits.single().days)
        val custom = saved.customExercises.single()
        assertNotEquals(hold.id, custom.id)
        assertEquals(listOf(SetMetric.DURATION), custom.loggingMetrics())
        assertEquals("", custom.instructions)
        assertEquals(listOf(bench, custom.id), added.exerciseIds)
        assertEquals("", added.prescriptions.first().note)
        assertEquals(listOf(4, 2), added.prescriptions.map { it.sets })
        assertEquals(listOf(true, false, false), added.toWorkout(1).exercises.last().sets.map { it.warmup })
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { store.load() == original }
        activity!!.recreate()
        await("Start workout")
        compose.onNodeWithText("Shared template").assertDoesNotExist()
    }

    @Test fun anUntrustedFileUriCannotChangeTheLog() {
        store.save(AppData(onboarding = OnboardingState(completed = true)))
        val view = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setDataAndType(Uri.fromFile(context.filesDir), TEMPLATE_MIME)
        activity = ActivityScenario.launch(view)
        await("Couldn’t open this file as an Open Factor template.")
        compose.onNodeWithText("Add to split").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        await("Start workout")
        assertTrue(store.load().routines.isEmpty())
    }
}
