package com.example

import com.example.asr.SentenceAssembler
import com.example.translate.*
import org.junit.Assert.*
import org.junit.Test

class InterpretationDirectionTest {
    @Test fun alternatingDirectionsAndFinalsDoNotInheritThePreviousTurn() {
        val router = UtteranceDirectionRouter()
        val turns = SentenceAssembler.splitSentences("我们明天九点开会。Please bring the latest drawing.")
        assertEquals(2, turns.size)
        assertEquals("zh", router.resolve("s1", 1, turns[0], null))
        assertEquals("en", router.resolve("s1", 2, turns[1], null))
        assertEquals("zh", router.resolve("s1", 3, "我们改到明天下午。", null))
        assertNull(router.resolve("s2", 1, "2026", null))
    }

    @Test fun ambiguousDraftsWaitAndLockedDraftsDoNotOscillate() {
        val router = UtteranceDirectionRouter()
        assertNull(router.resolve("s1", 1, "9:30 2026", null))
        assertNull(router.resolve("s1", 1, "IKEA", null))
        assertNull(router.resolve("s1", 1, "Alice", null))
        assertEquals("zh", router.resolve("s1", 1, "明天 9:30 开会", "en"))
        assertEquals("zh", router.resolve("s1", 1, "Please bring the latest drawing", null))
        assertEquals("en", router.resolve("s1", 2, "Please bring the latest drawing", null))
        assertEquals("zh", chineseEnglishEvidence("请在 Zoom 上开会"))
    }

    @Test fun audioHintsAreOnlyUsedWhenTextIsCompatible() {
        assertEquals("zh", chineseEnglishEvidence("中", "<|zh|>"))
        assertEquals("en", chineseEnglishEvidence("Premium", "en"))
        assertNull(chineseEnglishEvidence("42", "en"))
        assertEquals("zh", chineseEnglishEvidence("我们今天开会", "en"))
    }

    @Test fun unchangedNamesAndNumeralsAreNotASecondTranslationLine() {
        assertTrue(sameCaptionText("Alice", "Alice."))
        assertTrue(sameCaptionText("2026-12-18", "2026 / 12 / 18"))
        assertTrue(sameCaptionText("不 显 示 字 幕。", "不显示字幕"))
        assertFalse(sameCaptionText("Please bring the latest drawing", "请带上最新图纸"))
        assertEquals(setOf("zh"), InterpretationDirection("af", "en", true).requiredPacks)
    }

    @Test fun finalWithStrongChineseEvidenceCorrectsAnEnglishOpening() {
        val router = UtteranceDirectionRouter()
        assertEquals("en", router.resolve("s", 12, "Good morning", null))
        assertEquals("zh", router.resolve("s", 12, "Good morning，大家好，我们开始吧", null, isFinal = true))
        assertEquals("zh", router.resolve("s", 12, "Good morning draft", null))
        assertEquals("en", router.resolve("s", 13, "Please bring the latest drawing.", null, isFinal = true))
    }

    @Test fun englishIsBuiltInAndNeverRequiredAsARemoteModel() {
        val installed = setOf("zh")
        assertTrue(installed.containsAll(InterpretationDirection("en", "zh", true).requiredPacks))
        assertTrue(installed.containsAll(InterpretationDirection("zh", "en").requiredPacks))
        assertTrue(installed.containsAll(InterpretationDirection("en", "zh").requiredPacks))
        assertEquals(setOf("af", "zh"), InterpretationDirection("af", "zh").requiredPacks)
        assertEquals(setOf("af", "zh"), InterpretationDirection("zh", "af").requiredPacks)
    }
}
