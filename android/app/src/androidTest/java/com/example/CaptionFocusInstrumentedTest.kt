package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.TranscriptEntity
import com.example.ui.CaptionFocusScreen
import org.junit.Rule
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptionFocusInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun activeCaptionsHaveStopAndNoSetupChrome() {
        compose.setContent {
            MaterialTheme {
                CaptionFocusScreen(true, listOf(
                    TranscriptEntity(1, "我们明天九点开会。", "We will meet at nine tomorrow.", "zh", "en")
                ), null, null, {})
            }
        }
        compose.onNodeWithTag("focus_stop_button").assertIsDisplayed()
        compose.onNodeWithTag("main_navigation_bar").assertDoesNotExist()
        compose.onNodeWithTag("source_language_button").assertDoesNotExist()
        compose.onNodeWithText("We will meet at nine tomorrow.").assertIsDisplayed()
        compose.onNodeWithText("我们明天九点开会。").assertIsDisplayed()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("captureFocusScreenshot") == "true") {
            val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            File(instrumentation.targetContext.filesDir, "review-focus.png").outputStream().use {
                check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }
}
