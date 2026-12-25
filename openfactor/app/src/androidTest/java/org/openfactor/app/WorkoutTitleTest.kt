package org.openfactor.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutTitleTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aNameThatArrivesMeanwhileIsOnlyReplacedByWhatWasTyped() {
        var name by mutableStateOf("Push ")
        compose.setContent { OpenFactorTheme { WorkoutTitle(name, Color.White) { name = it } } }
        compose.onNodeWithText("Push ").performClick()
        compose.runOnIdle { name = "Upper" }
        compose.onNodeWithContentDescription("Workout name").performImeAction()
        compose.onNodeWithText("Upper").performClick()
        assertEquals("Upper", name)
        compose.runOnIdle { name = "Lower" }
        compose.onNodeWithContentDescription("Workout name").performTextReplacement("Chest")
        compose.onNodeWithContentDescription("Workout name").performImeAction()
        compose.onNodeWithText("Chest").assertExists()
        assertEquals("Chest", name)
    }
}
