package com.example

import com.example.overlay.bilingualCaptionRows
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionPairTest {
    @Test fun chineseAboveOtherLanguageBothDirections() {
        assertEquals(listOf("早上好", "Good morning"), bilingualCaptionRows("Good morning", "早上好", "en", "zh").map { it.text })
        assertEquals(listOf("早上好", "Goeiemôre"), bilingualCaptionRows("早上好", "Goeiemôre", "zh", "af").map { it.text })
    }

    @Test fun noDuplicateForSameLanguageAndOriginalCanBeHidden() {
        assertEquals(listOf("早上好"), bilingualCaptionRows("早上好", "早上好", "zh", "zh").map { it.text })
        assertEquals(listOf("Goeiemôre"), bilingualCaptionRows("早上好", "Goeiemôre", "zh", "af", false).map { it.text })
    }
}
