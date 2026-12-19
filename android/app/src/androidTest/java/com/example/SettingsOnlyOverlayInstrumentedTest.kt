package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ui.StartCaptionsButton
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsOnlyOverlayInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun startRowHasNoOverlayGestureAndInvokesOnlyCapture() {
        var requests = 0
        compose.setContent { MaterialTheme { StartCaptionsButton(true) { requests++ } } }
        compose.onNodeWithTag("toggle_floating_overlay_button").assertDoesNotExist()
        compose.onNodeWithTag("manual_overlay_button").assertDoesNotExist()
        compose.onNodeWithTag("start_capture_button").performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }
}
