package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w360dp-h720dp-xxhdpi")
class ChineseModelSetupTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun missingSetupDoesNotSwallowStartAndModelSectionsAreLocalized() {
        compose.onNodeWithTag("start_capture_button").performClick()
        compose.onNodeWithTag("error_banner").assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭提示").performClick()
        compose.onNodeWithTag("interpreter_more").performClick()
        compose.onNodeWithText("离线模型").performClick()
        compose.onNodeWithText("语音识别模型").assertIsDisplayed()
        val models = compose.onNodeWithTag("model_management_screen")
        models.performScrollToNode(hasTestTag("asr_card_xasr_zh_en"))
        compose.onNodeWithText("实时识别中文和英语，支持中英混说和标点。2026 年。").assertIsDisplayed()
        models.performScrollToNode(hasText("翻译语言包"))
        compose.onNodeWithText("翻译语言包").assertIsDisplayed()
        models.performScrollToNode(hasTestTag("lang_pack_en"))
        compose.onNodeWithText("内置").assertIsDisplayed()
        models.performScrollToNode(hasTestTag("lang_pack_zh"))
        compose.onNodeWithTag("download_lang_zh").assertIsDisplayed()
        compose.onNodeWithTag("vosk_models_card").assertDoesNotExist()
        models.performScrollToNode(hasTestTag("other_asr_options"))
        compose.onNodeWithTag("other_asr_options").performClick()
        models.performScrollToNode(hasTestTag("vosk_models_card"))
        compose.onNodeWithText("本地 Vosk 模型").assertIsDisplayed()
    }
}
