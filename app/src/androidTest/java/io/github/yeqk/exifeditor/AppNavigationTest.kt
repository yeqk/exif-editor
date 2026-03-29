package io.github.yeqk.exifeditor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class AppNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun bottomNavigationSwitchesToToolsTab() {
        composeRule.onNodeWithText("Open image or video").assertIsDisplayed()
        composeRule.onNodeWithText("Tools").performClick()
        composeRule.onNodeWithText("Specialized metadata tools").assertIsDisplayed()
        composeRule.onNodeWithText("Sync capture date from file modified date").assertIsDisplayed()
    }
}

