package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Deliberately deliver the same camera or gallery callback that started before the note was opened. */
class PlateCaptureTest {
    @get:Rule val compose = createComposeRule()
    private val bytes = byteArrayOf(1, 2, 3)
    private val received = mutableListOf<String>()
    private lateinit var scope: CoroutineScope
    private lateinit var shutter: Shutter
    private lateinit var plate: PlateReader
    private var visible by mutableStateOf(true)

    private fun display(): StateRestorationTester {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            if (visible) OpenFactorTheme {
                var note by rememberSavedText { "" }
                var editing by remember { mutableStateOf(false) }
                scope = rememberCoroutineScope()
                shutter = rememberShutter()
                plate = PlateReader(note, { editing = true }, { editing }) { photo ->
                    assertSame(bytes, photo)
                    assertFalse(editing)
                    received += note
                }
                Column { PlateControls(plate, shutter, true) { error("Unexpected barcode entry") } }
                if (editing) FoodNoteSheet(note, emptyList(), "Done", { editing = false }) { words, _ ->
                    note = words
                    editing = false
                }
            }
        }
        return restore
    }

    private fun delayedPhoto(gallery: Boolean) {
        display()
        val result = CompletableDeferred<ByteArray>()
        compose.runOnIdle {
            if (gallery) shutter.pick {}
            val original = plate
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                shutter.receive(gallery, { result.await() }, original::deliver)
            }
            assertTrue(shutter.busy)
            shutter.pick { fail("A second request overtook the first") }
        }
        compose.onNodeWithContentDescription("Type a barcode").assertDoesNotExist()
        compose.onNodeWithText("Add a note").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("The paneer is tofu")
        compose.runOnIdle { result.complete(bytes) }
        compose.runOnIdle {
            assertTrue(received.isEmpty())
            assertTrue(shutter.busy)
        }
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(5_000) { !shutter.busy }
        compose.runOnIdle { assertEquals(listOf("The paneer is tofu"), received) }
        compose.onNodeWithContentDescription("Type a barcode").assertExists()
    }

    @Test fun theCameraWaitsForTheEditedNote() = delayedPhoto(false)
    @Test fun theGalleryWaitsForTheEditedNote() = delayedPhoto(true)

    @Test fun rejectedAndFailedPhotosLeaveTheShutterReadyForAnotherCapture() {
        display()
        compose.runOnIdle {
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                shutter.receive(false, { bytes }) { /* The destination declined this photo. */ }
                assertFalse(shutter.busy)
                shutter.receive(false, { null }, plate::deliver)
                assertTrue(shutter.failed)
                shutter.receive(false, { bytes }, plate::deliver)
            }
        }
        compose.runOnIdle {
            assertFalse(shutter.failed)
            assertFalse(shutter.busy)
            assertEquals(listOf(""), received)
        }
    }

    @Test fun leavingWhileThePhotoWaitsCancelsDelivery() {
        display()
        compose.runOnIdle {
            plate.onNote()
            scope.launch(start = CoroutineStart.UNDISPATCHED) { shutter.receive(false, { bytes }, plate::deliver) }
            assertTrue(shutter.pressed)
            visible = false
        }
        compose.runOnIdle {
            assertFalse(shutter.busy)
            assertTrue(received.isEmpty())
        }
    }

    @Test fun returningFromThePickerAfterRecreationExcludesOtherRequestsUntilDelivery() {
        val restore = display()
        compose.runOnIdle { shutter.pick {} }
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertTrue(shutter.picking)
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                shutter.receive(false, { fail("Camera overtook the picker"); null }, plate::deliver)
                shutter.receive(true, { bytes }, plate::deliver)
                shutter.receive(true, { bytes }, plate::deliver)
            }
        }
        compose.runOnIdle {
            assertFalse(shutter.busy)
            assertEquals(listOf(""), received)
        }
    }
}
