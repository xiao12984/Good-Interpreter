package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.translate.InterpretationDirection
import com.example.translate.InterpretationSession
import com.example.translate.LocalTranslatorEngine
import com.example.translate.TranslationStatus
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.tasks.await
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineMlKitInstrumentedTest {
    @Test fun prepareChinesePackForDisposableEmulator() = runBlocking {
        assumeTrue("Explicit model preparation only", InstrumentationRegistry.getArguments().getString("prepareMlKitPacks") == "true")
        val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage("en").setTargetLanguage("zh").build())
        try {
            withTimeout(115_000) {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            }
        } finally {
            translator.close()
        }
    }

    @Test fun actualOfflineModelsTranslateBothWaysAndDoNotEchoWrongManualInput() = runBlocking {
        val registry = InstrumentationRegistry.getInstrumentation()
        assumeTrue("Requires both local ML Kit language packs; deliberately no model download in the test",
            InstrumentationRegistry.getArguments().getString("offlineMlKitPacksReady") == "true")
        val engine = LocalTranslatorEngine(registry.targetContext)
        assertTrue(engine.isModelDownloadedOnDisk("en"))
        assertTrue(engine.isModelDownloadedOnDisk("zh"))
        val automatic = InterpretationSession("android-device-test", InterpretationDirection("en", "zh", true))
        val manual = InterpretationSession("manual-device-test", InterpretationDirection("en", "zh", false))
        suspend fun submit(id: Long, speech: String, session: InterpretationSession) = withTimeout(15_000) {
            val next = async(start = CoroutineStart.UNDISPATCHED) {
                engine.translationFlow.first { it.utteranceId == id && it.sessionId == session.id }
            }
            engine.translateText(speech, utteranceId = id, session = session)
            next.await()
        }
        val first = submit(1, "我们明天九点开会。", automatic)
        assertEquals(TranslationStatus.TRANSLATED, first.status)
        assertEquals("zh", first.sourceLangCode)
        assertEquals("en", first.targetLangCode)
        val english = first.translatedText.lowercase()
        assertTrue(english.contains("tomorrow") && (english.contains("nine") || english.contains("9")))
        val next = submit(2, "Please bring the latest drawing.", automatic)
        assertEquals(TranslationStatus.TRANSLATED, next.status)
        assertEquals("zh", next.targetLangCode)
        assertTrue(next.translatedText.any { it in '\u4e00'..'\u9fff' })
        val again = submit(3, "我们明天下午见。", automatic)
        assertEquals(TranslationStatus.TRANSLATED, again.status)
        assertEquals("en", again.targetLangCode)
        val mismatch = submit(4, "我们明天九点开会。", manual)
        assertEquals(TranslationStatus.WRONG_INPUT, mismatch.status)
        assertTrue(mismatch.translatedText.isBlank())
    }
}
