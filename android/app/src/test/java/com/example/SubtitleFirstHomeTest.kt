package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.TranscriptEntity
import com.example.ui.CaptureSourceSetting
import com.example.ui.InterpreterHome
import com.example.ui.InterpreterTopBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], qualifiers = "w360dp-h720dp-xxhdpi")
class SubtitleFirstHomeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun captionAreaDominatesEvenWithLargeTextAndStartOnlyCaptures() {
        var starts = 0
        var swaps = 0
        var automatic = 0
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(300.dp, 440.dp)) {
                        InterpreterHome(
                            rows = emptyList(), sourceLabel = "英语", targetLabel = "中文", automatic = true,
                            languages = emptyList(), onAutomatic = { automatic++ },
                            onSpokenLanguage = {}, onTranslatedLanguage = {}, onSwap = { swaps++ },
                            showMediaSource = false, preparing = false, ready = true,
                            onOpenModels = {}, onPrepare = {}, onStart = { starts++ }
                        )
                    }
                }
            }
        }
        val caption = compose.onNodeWithTag("home_caption_area").getUnclippedBoundsInRoot()
        val controls = compose.onNodeWithTag("home_language_row").getUnclippedBoundsInRoot()
        val start = compose.onNodeWithTag("start_capture_button").getUnclippedBoundsInRoot()
        assertTrue(caption.bottom - caption.top > 200.dp)
        assertTrue(caption.bottom <= controls.top)
        assertTrue(controls.bottom <= start.top)
        compose.onNodeWithText("开始翻译").assertIsDisplayed()
        compose.onNodeWithTag("speech_model_line").assertDoesNotExist()
        compose.onNodeWithTag("main_navigation_bar").assertDoesNotExist()
        compose.onNodeWithTag("manual_overlay_button").assertDoesNotExist()
        compose.onNodeWithTag("audio_source").assertDoesNotExist()
        compose.onNodeWithTag("media_source_status").assertDoesNotExist()
        compose.onNodeWithTag("swap_languages_button").performClick().performClick()
        compose.onNodeWithTag("source_language_button").performClick()
        compose.onNodeWithText("自动识别中英").performClick()
        compose.onNodeWithTag("start_capture_button").performClick()
        compose.runOnIdle {
            assertEquals(2, swaps)
            assertEquals(1, automatic)
            assertEquals(1, starts)
        }
    }

    @Test fun lateFinalRowsDoNotJumpWhenReadingOlderCaptions() {
        fun entry(i: Int) = TranscriptEntity(i.toLong(), "原文 $i", "Translated caption $i", "zh", "en")
        val rows = mutableStateOf((1..24).map(::entry))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(300.dp, 400.dp)) {
                    InterpreterHome(
                        rows = rows.value, sourceLabel = "英语", targetLabel = "中文", automatic = true,
                        languages = emptyList(), onAutomatic = {}, onSpokenLanguage = {},
                        onTranslatedLanguage = {}, onSwap = {}, showMediaSource = false,
                        preparing = false, ready = true, onOpenModels = {}, onPrepare = {}, onStart = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Translated caption 24").assertIsDisplayed()
        val feed = compose.onNodeWithTag("home_caption_area")
        feed.performTouchInput { swipeDown(durationMillis = 1200) }
        compose.waitForIdle()
        compose.runOnIdle { rows.value = rows.value + entry(25) }
        compose.onNodeWithText("Translated caption 25").assertDoesNotExist()
    }

    @Test fun overflowOwnsHistoryModelsAndSettings() {
        var choices = ""
        compose.setContent {
            MaterialTheme {
                InterpreterTopBar("同声传译", null, { choices += "H" }, { choices += "M" }, { choices += "S" })
            }
        }
        compose.onNodeWithText("同声传译").assertIsDisplayed()
        for (expected in listOf("历史记录", "离线模型", "设置")) {
            compose.onNodeWithTag("interpreter_more").performClick()
            compose.onNodeWithText(expected).performClick()
        }
        compose.runOnIdle { assertEquals("HMS", choices) }
    }

    @Test fun soundSourceControlsLiveOnlyOnTheSettingsSurface() {
        val chosen = mutableListOf<Boolean>()
        compose.setContent { MaterialTheme { CaptureSourceSetting(true) { chosen += it } } }
        compose.onNodeWithTag("settings_audio_source_false").performClick()
        compose.onNodeWithTag("settings_audio_source_true").performClick()
        compose.runOnIdle { assertEquals(listOf(false, true), chosen) }
    }
}
