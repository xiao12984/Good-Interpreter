package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Launch the real activity without touching permissions, downloading models or starting a session. */
@RunWith(AndroidJUnit4::class)
class StartupSmokeInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun coldLaunchShowsCaptionsHomeBeforeAnyPermissions() {
        compose.onNodeWithTag("subtitle_first_home").assertIsDisplayed()
        compose.onNodeWithTag("start_capture_button").assertIsDisplayed()
    }
}
