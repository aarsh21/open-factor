package org.openfactor.app

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.os.ParcelFileDescriptor
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class QuickPhotoJourneyTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = WorkoutStore(instrumentation.targetContext)
    private val today = LocalDate.now()
    private lateinit var before: AppData
    private val camera = StandInCamera()

    @Before fun ready() {
        before = store.load()
        // Only the records are put back afterwards, not the pictures, so this never runs over somebody's own.
        check(before.progressPhotos.isEmpty()) { "Run this on a phone without progress photos" }
        // UiAutomation can grant this itself only from Android 9 on.
        val grant = instrumentation.uiAutomation.executeShellCommand("pm grant ${instrumentation.targetContext.packageName} ${Manifest.permission.CAMERA}")
        ParcelFileDescriptor.AutoCloseInputStream(grant).use { it.readBytes() }
        instrumentation.addMonitor(camera)
    }

    @After fun putBack() {
        instrumentation.removeMonitor(camera)
        store.save(before)
    }

    private fun start(vararg photos: ProgressPhotoRecord) = store.save(AppData(onboarding = OnboardingState(completed = true), progressPhotos = photos.toList()))
    private fun await(matcher: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun touch(description: String) { await(hasContentDescription(description)); compose.onNodeWithContentDescription(description).performSemanticsAction(SemanticsActions.OnClick) }
    private fun openFromDashboard() {
        await(hasText("Dashboard"))
        compose.onNodeWithText("Dashboard").performClick()
        await(hasScrollToNodeAction())
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Progress photos"))
        compose.onNodeWithText("Progress photos").performSemanticsAction(SemanticsActions.OnClick)
    }
    private fun nothingIsLeftOpen() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close photos").assertDoesNotExist()
        compose.onNodeWithContentDescription("Take Back photo").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun leavingTheCameraWithoutAPhotoLeavesNothingOpen() {
        start()
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromDashboard()
            listOf("Back", "Side").forEachIndexed { index, pose ->
                touch("Take $pose photo")
                compose.waitUntil(15_000) { camera.opened == index + 1 }
                nothingIsLeftOpen()
            }
            assertTrue(store.load().progressPhotos.isEmpty())
            compose.onNodeWithContentDescription("Back").performClick()
            await(hasText("Progress photos"))
        }
    }

    @Test fun aPhotoIsSavedAsItIsTakenAndUndoTakesOnlyThatOneOut() {
        start()
        camera.takes = true
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromDashboard()
            touch("Take Front photo")
            await(hasContentDescription("Front photo"))
            assertEquals(setOf(PhotoPosition.FRONT), store.load().progressPhotos.single().photos.keys)
            nothingIsLeftOpen()
            touch("Take Side photo")
            await(hasText("Side photo saved"))
            assertEquals(setOf(PhotoPosition.FRONT, PhotoPosition.SIDE), store.load().progressPhotos.single().photos.keys)
            assertEquals(today, store.load().progressPhotos.single().date)
            compose.onNodeWithText("Undo").performClick()
            await(hasContentDescription("Take Side photo"))
            assertEquals(setOf(PhotoPosition.FRONT), store.load().progressPhotos.single().photos.keys)
        }
    }

    @Test fun aPhotoThatCouldNotBeCopiedWaitsForAnotherTry() {
        start()
        camera.takes = true
        camera.loses = true
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromDashboard()
            touch("Take Front photo")
            await(hasText("Photo not saved"))
            assertTrue(store.load().progressPhotos.isEmpty())
            // Back is no answer: only the two buttons are.
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
            compose.onNodeWithText("Photo not saved").assertIsDisplayed()
            camera.picture!!.let { (file, bytes) -> file.writeBytes(bytes) }
            compose.onNodeWithText("Try again").performClick()
            await(hasContentDescription("Front photo"))
            assertEquals(setOf(PhotoPosition.FRONT), store.load().progressPhotos.single().photos.keys)
        }
    }

    @Test fun aPhotoTakenWhileTheAppWasRebuiltIsStillSaved() {
        start()
        camera.takes = true
        camera.waits = true
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromDashboard()
            touch("Take Front photo")
            lateinit var main: Activity
            var front: Activity? = null
            compose.waitUntil(15_000) {
                instrumentation.runOnMainSync {
                    front = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).singleOrNull { it is HealthConnectRationaleActivity }
                }
                front != null
            }
            instrumentation.runOnMainSync {
                main = ActivityLifecycleMonitorRegistry.getInstance().let { all -> Stage.entries.flatMap(all::getActivitiesInStage).first { it is MainActivity && !it.isDestroyed } }
                main.recreate()
                front!!.setResult(Activity.RESULT_OK)
                front!!.finish()
            }
            await(hasContentDescription("Front photo"))
            assertTrue(main.isDestroyed)
            assertEquals(setOf(PhotoPosition.FRONT), store.load().progressPhotos.single().photos.keys)
        }
    }

    @Test fun plusPhotosOpensThePosesWithoutLaunchingAnyCamera() {
        start()
        ActivityScenario.launch(MainActivity::class.java).use {
            touch("Quick actions")
            await(hasText("Log photos"))
            compose.onNodeWithText("Log photos").performClick()
            listOf("Front", "Side", "Back").forEach { pose -> await(hasContentDescription("Take $pose photo")) }
            nothingIsLeftOpen()
            assertEquals(0, camera.opened)
        }
    }

    @Test fun theLibraryAndOtherDaysHaveTheirOwnSheet() {
        start()
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromDashboard()
            touch("Add photos from your library")
            listOf("Front", "Side", "Back").forEach { pose -> await(hasContentDescription("Choose $pose photo")) }
            compose.onNode(hasSetTextAction()).assertIsNotFocused()
            compose.onNodeWithContentDescription("Change photo date").assertIsDisplayed()
            touch("Close photos")
            nothingIsLeftOpen()
            assertTrue(store.load().progressPhotos.isEmpty())
        }
    }

    @Test fun theDashboardSaysOnlyWhenTheLastPhotoWasTaken() {
        start(ProgressPhotoRecord("now", today, mapOf(PhotoPosition.FRONT to "a".repeat(64)), "After legs"),
            ProgressPhotoRecord("then", today.minusDays(1), mapOf(PhotoPosition.SIDE to "b".repeat(64)), "Side only"))
        ActivityScenario.launch(MainActivity::class.java).use {
            await(hasText("Dashboard"))
            compose.onNodeWithText("Dashboard").performClick()
            await(hasScrollToNodeAction())
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Progress photos"))
            compose.onNode(hasText("Progress photos") and hasText("Today")).assertExists()
            compose.onNodeWithContentDescription("Take Side photo").assertDoesNotExist()
            openFromDashboard()
            await(hasContentDescription("Front photo"))
            compose.onNodeWithContentDescription("Take Side photo").assertExists()
            touch("Edit photos $today")
            await(hasContentDescription("View Front photo"))
            compose.onAllNodesWithText("After legs").assertCountEquals(2)
            touch("Close photos")
            await(hasContentDescription("Edit photos ${today.minusDays(1)}"))
        }
    }
}

/** Answers for the phone's camera app: backs out, or leaves a picture where the app asked for it. */
private class StandInCamera : Instrumentation.ActivityMonitor() {
    @Volatile var opened = 0
    @Volatile var takes = false
    /** Keeps its answer back, as the real one does while the person is still in it. */
    @Volatile var waits = false
    /** The file cannot be read at first, as when storage gives out. [picture] is what it should have held. */
    @Volatile var loses = false
    @Volatile var picture: Pair<File, ByteArray>? = null

    override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
        if (intent.action != MediaStore.ACTION_IMAGE_CAPTURE) return null
        opened++
        if (takes) {
            @Suppress("DEPRECATION") val uri = intent.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)!!
            val picture = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF557799.toInt() + opened) }
            InstrumentationRegistry.getInstrumentation().targetContext.contentResolver.openOutputStream(uri)!!.use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (loses) File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "photo-captures/${uri.lastPathSegment}").let { this.picture = it to it.readBytes(); it.delete() }
        }
        // Another page of the app stands in front, as the camera would, until the test finishes it.
        if (waits) { intent.setClassName(InstrumentationRegistry.getInstrumentation().targetContext, HealthConnectRationaleActivity::class.java.name); return null }
        return Instrumentation.ActivityResult(if (takes) Activity.RESULT_OK else Activity.RESULT_CANCELED, null)
    }
}
