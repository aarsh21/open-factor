package org.openfactor.app

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A newer version, from the first word about it to Android's own installer, against a release made for this test. */
@RunWith(AndroidJUnit4::class)
class UpdateJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val kept get() = context.getSharedPreferences("app-updates", Context.MODE_PRIVATE)
    private val releases = FakeReleases()
    private val scope = CoroutineScope(Dispatchers.Main)
    private var center: UpdateCenter? = null
    private lateinit var before: Map<String, *>

    @Before fun fresh() {
        before = kept.all
        kept.edit().clear().commit()
        File(context.cacheDir, "updates").deleteRecursively()
        UpdateCenter.stand = { context, scope -> center(context, scope).also { center = it } }
    }
    @After fun restore() {
        UpdateCenter.stand = null
        scope.cancel()
        File(context.cacheDir, "updates").deleteRecursively()
        kept.edit().clear().apply { before.forEach { (key, value) -> when (value) { is String -> putString(key, value); is Long -> putLong(key, value); is Boolean -> putBoolean(key, value) } } }.commit()
    }

    private fun center(context: Context = this.context, scope: CoroutineScope = this.scope, accepts: Boolean = true) =
        UpdateCenter(context, scope, possible = true, source = releases, accepts = { accepts })
    private fun exists(matcher: SemanticsMatcher) = runCatching { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun await(text: String) = await(hasText(text))
    /** The app leaves people alone for its first seconds. The test clock passes them at once. */
    private fun awaitLook(done: () -> Boolean) = compose.waitUntil(20_000) { done() || false.also { compose.mainClock.advanceTimeBy(500) } }
    private fun awaitOffer(text: String) = awaitLook { exists(hasText(text)) }
    /** Everything the centers without an activity had begun is over, also what they should not have begun. */
    private fun finished() = runBlocking { withTimeout(10_000) { scope.coroutineContext.job.children.toList().joinAll() } }
    private fun tap(text: String) {
        val button = (hasText(text) or hasContentDescription(text)) and hasClickAction()
        await(button)
        compose.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun journey(data: AppData = AppData(), intent: Intent? = null, test: (ActivityScenario<MainActivity>) -> Unit) {
        val store = WorkoutStore(context)
        val saved = store.load()
        try {
            store.save(data.copy(onboarding = OnboardingState(completed = true)))
            val activity = if (intent == null) ActivityScenario.launch(MainActivity::class.java)
                else ActivityScenario.launch<MainActivity>(intent)
            activity.use(test)
        } finally { store.save(saved) }
    }

    @Test fun aNewVersionIsOfferedOnceFetchedAndHandedToAndroid() = journey {
        awaitOffer("9.1.0 is out")
        // Two versions came out, and both say what they brought.
        await("Rest days on the calendar"); await("Share a workout")
        tap("Update · 1 MB")
        await("Getting 9.1.0")
        releases.gate.release(1)
        compose.waitUntil(10_000) { (center!!.state.value as? UpdateState.Getting)?.let { it.bytes > 0 } == true }
        tap("Stop")
        await("Out now · 1 MB")
        releases.gate.release(100)
        tap("Update")
        await("Ready to install")
        assertEquals("the second time carries on where the first stopped", 0L, releases.startedAt.first())
        assertTrue(releases.startedAt.last() > 0)
        assertTrue(exists(hasText("Install") and hasClickAction()))
        val intent = center!!.installer()!!
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertTrue("the installer can read exactly this file", context.contentResolver.openInputStream(intent.data!!)!!.use { it.readBytes() }.contentEquals(releases.file))
        tap("Back")
        // It waits where Settings is, and nowhere else.
        compose.onNode(hasText("Settings") and isSelectable()).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "An update is waiting"))
        tap("Settings")
        tap("Update to 9.1.0")
        await("Ready to install")
    }

    @Test fun notNowMeansNotNow() {
        journey { awaitOffer("9.1.0 is out"); tap("Not now"); compose.waitUntil(10_000) { !exists(hasText("9.1.0 is out")) } }
        // Started again the same day: nothing is asked, and it still knows.
        val asked = releases.looked
        journey { tap("Settings"); await("Update to 9.1.0"); assertEquals(asked, releases.looked) }
        kept.edit().remove("looked").commit()
        releases.version = "9.2.0"
        val before = releases.looked
        journey {
            awaitLook { releases.looked > before && center?.state?.value?.update?.version == AppVersion(9, 2, 0) }
            compose.waitForIdle()
            assertFalse("not again within days, even for another version", exists(hasText("9.2.0 is out")))
            tap("Settings")
            await("Update to 9.2.0")
        }
    }

    @Test fun aWorkoutIsNeverInterrupted() {
        kept.edit().putString("seen", "0.1.0").commit()
        // Asked on the first workout, its dialog would keep the app from ever coming to the front.
        if (android.os.Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        journey(AppData(active = Workout(name = "Upper", startedAt = System.currentTimeMillis()))) {
            awaitLook { center?.state?.value is UpdateState.Found }
            compose.waitForIdle()
            assertFalse(exists(hasText("9.1.0 is out")))
            assertFalse(exists(hasTestTag("What’s new")))
        }
    }

    @Test fun returningByNotificationClosesExerciseInfoAndAllowsNewsAndUpdatesAfterFinish() {
        kept.edit().putString("seen", center().notes()[1].version.toString()).commit()
        if (android.os.Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val bench = SessionExercise(exerciseId = "19f5c6f170d8808bb424e98de4472a7e",
            sets = listOf(LoggedSet(weightKg = 47.5, reps = 8, completed = true)))
        val workout = Workout(name = "Upper", exercises = listOf(bench), selectedExerciseId = bench.id)
        // ActivityScenario follows lifecycle events only while the activity's intent matches its launch.
        val notification = Intent(context, MainActivity::class.java).setAction(WorkoutNotifications.OPEN_WORKOUT)
        journey(AppData(active = workout, preferences = Preferences(rateEffortAfterExercise = false)), notification) { activity ->
            tap("Minimize workout")
            tap("Exercises")
            await(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextReplacement("barbell bench press")
            tap("Barbell Bench Press")
            tap("Exercise settings")
            tap("Info")
            await(hasContentDescription("Close info"))
            activity.onActivity { it.startActivity(Intent(notification).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            await(hasContentDescription("Minimize workout"))
            compose.onNodeWithContentDescription("Close info").assertDoesNotExist()
            tap("Finish")
            await("Finish workout?")
            compose.onAllNodesWithText("Finish").onLast().performClick()
            await("Workout complete")
            tap("Done")
            await(hasTestTag("What’s new"))
            tap("Done")
            awaitOffer("9.1.0 is out")
        }
    }

    @Test fun whatIsNewIsShownOnceAfterAnUpdateAndNeverOnANewPhone() {
        releases.version = "0.0.1"
        journey { await("Start workout"); assertFalse(exists(hasTestTag("What’s new"))) }
        val newest = center().notes().first()
        assertEquals("the notes know this version", thisVersion.toString(), newest.version.toString())
        kept.edit().putString("seen", center().notes()[1].version.toString()).commit()
        journey {
            await(hasTestTag("What’s new"))
            newest.changes.forEach { await(it.title) }
            tap("Done")
            await("Start workout")
            // It stays readable for whoever closed it too soon.
            tap("Settings")
            // Low on a small phone, where the floating navigation would take a tap at its centre.
            compose.onNodeWithText("What’s new").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            await("You have the newest version")
            await(newest.changes.first().title)
        }
        journey { await("Start workout"); assertFalse(exists(hasTestTag("What’s new"))) }
    }

    @Test fun whatWentWrongIsSaidAndCanBeTriedAgain() {
        fun <T : UpdateState> UpdateCenter.reach(type: Class<T>): T { compose.waitUntil(20_000) { type.isInstance(state.value) }; return type.cast(state.value)!! }
        releases.gate.release(1_000)
        val updates = center()
        releases.offline = true
        updates.look(quietly = true)
        compose.waitUntil(10_000) { releases.looked == 1 }
        assertEquals("nobody asked, so nothing is said", UpdateState.Quiet, updates.state.value)
        compose.waitUntil(10_000) { if (updates.state.value == UpdateState.Quiet) updates.look(); updates.state.value is UpdateState.Stuck }
        assertEquals(UpdateProblem.OFFLINE, updates.reach(UpdateState.Stuck::class.java).problem)
        releases.offline = false; releases.damaged = true
        updates.look(); updates.reach(UpdateState.Found::class.java)
        updates.fetch()
        assertEquals(UpdateProblem.DAMAGED, updates.reach(UpdateState.Stuck::class.java).problem)
        assertTrue("nothing damaged is kept", File(context.cacheDir, "updates").listFiles().orEmpty().isEmpty())
        assertNull("and nothing can be installed", updates.installer())

        // The release behind it was withdrawn: trying again asks what there is now instead of the same file for ever.
        releases.version = "0.0.1"
        updates.fetch()
        updates.reach(UpdateState.Newest::class.java)
        releases.version = "9.1.0"; releases.damaged = false
        kept.edit().clear().commit()
        val wary = center(accepts = false)
        assertEquals("a file that did not fit is asked about again", UpdateState.Quiet, wary.state.value)
        wary.look(); wary.reach(UpdateState.Found::class.java); wary.fetch()
        assertEquals(UpdateProblem.REFUSED, wary.reach(UpdateState.Stuck::class.java).problem)
        // This test's own copy is not signed by the project, so it never asks at all.
        val looked = releases.looked
        val own = UpdateCenter(context, scope, source = releases)
        assertFalse(own.possible)
        own.look(); own.lookNowAndThen()
        assertEquals(looked, releases.looked)
    }

    @Test fun anOutageIsNotMetWithAQuestionEveryTimeTheAppOpens() {
        val updates = center()
        releases.offline = true
        updates.lookNowAndThen()
        compose.waitUntil(10_000) { kept.contains("tried") }
        finished()
        updates.lookNowAndThen(); center().lookNowAndThen()
        finished()
        assertEquals(1, releases.looked)
        releases.offline = false
        updates.look()
        compose.waitUntil(10_000) { updates.state.value is UpdateState.Found }
    }

    @Test fun onlyANewerCopySignedByTheSamePeopleIsAccepted() {
        val installed = InstalledApp(context)
        val own = installed.read(File(context.applicationInfo.sourceDir))!!
        assertEquals("the certificate of a file can be read on this Android", 1, own.signers.size)
        assertFalse("the same version", installed.canBecome(File(context.applicationInfo.sourceDir)))
        assertTrue(own.canBecome(own.copy(code = own.code + 1)))
        val other = installed.read(File("/system/framework/framework-res.apk"))!!
        assertFalse("somebody else's", own.canBecome(own.copy(code = own.code + 1, signers = other.signers)))
        assertFalse("nobody's", own.canBecome(own.copy(code = own.code + 1, signers = emptySet())))
        assertFalse(own.canBecome(own.copy(name = other.name, code = own.code + 1)))
        assertNull(installed.read(File(context.cacheDir, "nothing.apk")))
    }

    @Test fun lookingByItselfCanBeTurnedOff() {
        val updates = center()
        updates.setAutomatic(false)
        updates.lookNowAndThen()
        finished()
        assertEquals(0, releases.looked)
        assertFalse("and it stays off", center().automatic.value)
        updates.setAutomatic(true)
        updates.lookNowAndThen()
        compose.waitUntil(10_000) { updates.state.value is UpdateState.Found }
        finished()
        updates.lookNowAndThen()
        finished()
        assertEquals("once a day", 1, releases.looked)
    }
}
