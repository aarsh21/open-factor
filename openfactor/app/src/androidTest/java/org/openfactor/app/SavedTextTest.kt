package org.openfactor.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A field that loses focus during teardown writes its older text after the screen was saved. */
@RunWith(AndroidJUnit4::class)
class SavedTextTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aLateWriteFromTheOldScreenDoesNotReachTheSavedText() {
        var registry by mutableStateOf<SaveableStateRegistry?>(SaveableStateRegistry(null) { true })
        lateinit var text: MutableState<String>
        compose.setContent {
            registry?.let { CompositionLocalProvider(LocalSaveableStateRegistry provides it) { text = rememberSavedText { "" } } }
        }
        compose.runOnIdle { text.value = "bench" }
        val saved = compose.runOnIdle { registry!!.performSave() }
        compose.runOnIdle {
            text.value = ""
            registry = null
        }
        compose.runOnIdle { registry = SaveableStateRegistry(saved) { true } }
        compose.runOnIdle { assertEquals("bench", text.value) }
    }
}
