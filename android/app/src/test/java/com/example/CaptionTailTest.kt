package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.TranscriptEntity
import com.example.translate.TranslationResult
import com.example.ui.CaptionFocusScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h720dp-xxhdpi")
class CaptionTailTest {
    @get:Rule val compose = createComposeRule()
    private fun row(i: Int) = TranscriptEntity(i.toLong(), "原文 $i", "Translated caption $i", "zh", "en")
    private val rows = mutableStateOf((1..24).map(::row))
    private val draft = mutableStateOf<TranslationResult?>(null)
    private fun setup(scale: Float, height: Int = 420) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
            MaterialTheme {
                Box(Modifier.requiredSize(300.dp, height.dp)) {
                    CaptionFocusScreen(true, rows.value, draft.value, null, {})
                }
            }
        }
    }

    @Test fun newestRestsAboveBottomOnSmallScreenWithLargeText() {
        setup(1.8f, 330)
        val feed = compose.onNodeWithTag("focus_caption_list").getUnclippedBoundsInRoot()
        val last = compose.onNodeWithText("Translated caption 24").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(feed.bottom - last.bottom >= 32.dp)
        assertTrue(feed.bottom - last.bottom < 90.dp)
        compose.onNodeWithTag("focus_stop_button").assertIsDisplayed()
    }

    @Test fun growsDraftWithoutDuplicateFinalAndLeavesManualScrollAlone() {
        setup(1f)
        compose.runOnIdle {
            draft.value = TranslationResult("新草稿", "New draft", "zh", "en", isFinal = false, utteranceId = 25L)
        }
        compose.onNodeWithText("New draft").assertIsDisplayed()
        val feed = compose.onNodeWithTag("focus_caption_list")
        val end = feed.getUnclippedBoundsInRoot().bottom
        val last = compose.onNodeWithText("New draft").getUnclippedBoundsInRoot()
        assertTrue(end - last.bottom >= 30.dp)
        compose.runOnIdle { rows.value = rows.value + row(25) }
        compose.onNodeWithText("Translated caption 25").assertIsDisplayed()
        compose.onNodeWithText("New draft").assertDoesNotExist()
        feed.performTouchInput { swipeDown(durationMillis = 1200) }
        compose.waitForIdle()
        compose.runOnIdle { rows.value = rows.value + row(26) }
        compose.onNodeWithText("Translated caption 26").assertDoesNotExist()
    }
}
