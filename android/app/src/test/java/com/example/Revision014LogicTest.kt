package com.example

import com.example.asr.SentenceAssembler
import com.example.data.ExportCaptionTrack
import com.example.data.SessionEntity
import com.example.data.SessionSrt
import com.example.data.TranscriptEntity
import com.example.translate.InterpretationDirection
import com.example.ui.OfflineReadiness
import com.example.ui.CaptureStartAttempt
import org.junit.Assert.*
import org.junit.Test

class Revision014LogicTest {
    @Test fun asrOnlyIsNotReadyAndEnglishIsBuiltIn() {
        val packs = InterpretationDirection("en", "zh", automatic = true).requiredPacks
        assertEquals(setOf("zh"), packs)
        val first = OfflineReadiness(true, true, packs, emptySet(), false)
        assertFalse(first.ready)
        assertEquals("语音识别：已安装", first.speechStatus)
        assertEquals("中文翻译包：未下载", first.packStatus)
        assertTrue(first.blockedReason!!.contains("中文"))
        val restored = OfflineReadiness(true, true, packs, setOf("zh"), false)
        assertTrue(restored.ready)
        assertNull(restored.blockedReason)
        assertFalse(restored.copy(checking = true).ready)
        assertFalse(restored.copy(recognizerInstalled = false).ready)
        assertFalse(restored.copy(recognizerCompatible = false).ready)
        assertEquals(setOf("af", "zh"), InterpretationDirection("af", "zh").requiredPacks)
    }

    @Test fun punctuationDoesNotSplitOneLanguageDraftIntoMultipleFinals() {
        val english = "Good morning. Please bring the drawing. Then call me."
        val chinese = "我们明天见。记得带上最新的图纸。谢谢！"
        assertEquals(listOf(english), SentenceAssembler.passageParts(english, true))
        assertEquals(listOf(chinese), SentenceAssembler.passageParts(chinese, true))
        val mixed = "$english $chinese"
        assertEquals(listOf(mixed), SentenceAssembler.passageParts(mixed, false))
        assertEquals(listOf(english, chinese), SentenceAssembler.passageParts(mixed, true))
    }

    @Test fun srtUsesCapturedOrderAndKeepsBilingualPairsDespiteLateDelivery() {
        val session = SessionEntity("s", 1000, 8000)
        val before = TranscriptEntity(10, "Before", "前面", "en", "zh", 2500, "s")
        val after = TranscriptEntity(11, "After", "后面", "en", "zh", 4500, "s")
        val album = TranscriptEntity(12, "Late flush", "", "en", "zh", 8200, "s")
        val other = TranscriptEntity(13, "OTHER SESSION", "", "en", "zh", 1000, "other")
        val srt = SessionSrt.encode(session, listOf(after, other, album, before, after), ExportCaptionTrack.BILINGUAL)
        assertTrue(srt.contains("00:00:01,500 --> 00:00:03,300"))
        assertTrue(srt.contains("前面\nBefore") && srt.contains("后面\nAfter"))
        assertTrue(srt.indexOf("Before") < srt.indexOf("After"))
        assertTrue(srt.indexOf("After") < srt.indexOf("Late flush"))
        assertEquals(1, "After".toRegex().findAll(srt).count())
        assertFalse(srt.contains("OTHER SESSION"))
        assertTrue(srt.contains("（无译文）"))
        assertTrue(srt.endsWith("\n\n"))
    }

    @Test fun srtKeepsTracksSeparateAndMergesTiedTimesWithoutLosingOrder() {
        val session = SessionEntity("s", 30)
        val first = TranscriptEntity(1, "first", "第一行", "en", "zh", 29, "s")
        val second = TranscriptEntity(2, "second", "第二行", "en", "zh", 29, "s")
        val orig = SessionSrt.encode(session, listOf(second, first), ExportCaptionTrack.ORIGINAL)
        assertTrue(orig.contains("00:00:00,000 --> 00:00:01,800\nfirst\nsecond"))
        assertFalse(orig.contains("第一行"))
        val translated = SessionSrt.encode(session, listOf(second, first), ExportCaptionTrack.TRANSLATION)
        assertTrue(translated.contains("第一行\n第二行"))
        assertFalse(translated.contains("first"))
    }
    @Test fun backwardsWallClockCannotReverseSpokenOrder() {
        val session = SessionEntity("s", 1000, 9000)
        val before = TranscriptEntity(40, "before", "之前", "en", "zh", 5000, "s")
        val after = TranscriptEntity(41, "after", "之后", "en", "zh", 2000, "s")
        val srt = SessionSrt.encode(session, listOf(after, before), ExportCaptionTrack.BILINGUAL)
        assertTrue(srt.contains("00:00:04,000 --> "))
        assertTrue(srt.indexOf("之前") < srt.indexOf("之后"))
        assertTrue(srt.indexOf("before") < srt.indexOf("after"))
    }

    @Test fun duplicateStartAndStalePermissionCannotDispatchAgain() {
        val attempts = CaptureStartAttempt()
        assertTrue(attempts.begin())
        val first = attempts.current
        assertFalse(attempts.begin())
        assertTrue(attempts.matches(first))
        assertTrue(attempts.dispatch())
        assertFalse(attempts.dispatch())
        attempts.clear()
        assertFalse(attempts.matches(first))
        assertTrue(attempts.begin())
        assertFalse(attempts.matches(first))
        assertTrue(attempts.dispatch())
    }

    @Test fun snapshotBeforeLateTailNeverMisrepresentsOtherSessionOrReordersPairs() {
        val session = SessionEntity("s", 1000, 8000)
        val early = TranscriptEntity(31, "First line", "第一句", "en", "zh", 3000, "s")
        val late = TranscriptEntity(32, "Last line", "最后一句", "en", "zh", 7000, "s")
        val current = SessionSrt.encode(session, listOf(early), ExportCaptionTrack.BILINGUAL)
        assertFalse(current.contains("Last line"))
        val updated = SessionSrt.encode(session, listOf(late, early), ExportCaptionTrack.BILINGUAL)
        assertTrue(updated.contains("第一句\nFirst line") && updated.contains("最后一句\nLast line"))
        assertTrue(updated.indexOf("First line") < updated.indexOf("Last line"))
    }

}
