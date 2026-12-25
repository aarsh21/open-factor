package org.openfactor.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageTabsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tabsCanComeAndGoWhileThePageIsOpen() {
        val few = listOf("Exercises", "Everything")
        val many = listOf("Best lift", "Exercises", "Everything lifted", "This month", "Shape")
        var names by mutableStateOf(few)
        compose.setContent {
            OpenFactorTheme {
                val pages = rememberPagerState { names.size }
                Column(Modifier.width(280.dp)) {
                    PageTabs(names, pages)
                    HorizontalPager(pages) { Text("Page $it") }
                }
            }
        }
        // To the far end with more of them, which the row has to slide for, and back to fewer than the page that was open.
        repeat(2) {
            compose.runOnIdle { names = many }
            compose.onNodeWithText("Shape").performScrollTo().performClick()
            compose.onNodeWithText("Shape").assertIsSelected().assertIsDisplayed()
            compose.onNodeWithText("Page 4").assertIsDisplayed()
            compose.runOnIdle { names = few }
            compose.onNodeWithText("Everything").assertIsSelected().assertIsDisplayed()
            compose.onNodeWithText("Exercises").performClick().assertIsSelected()
        }
    }
}
