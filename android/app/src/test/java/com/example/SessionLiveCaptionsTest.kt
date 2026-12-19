package com.example

import com.example.data.TranscriptEntity
import com.example.service.SessionLiveCaptions
import org.junit.Assert.*
import org.junit.Test

class SessionLiveCaptionsTest {
    @Test fun diskFailureCannotRemoveFinalAndOldResultsCannotEnterTheNewSession() {
        val spoken = TranscriptEntity(12, "我们开会。", "Let's meet.", "zh", "en", 100L, "old")
        val old = SessionLiveCaptions(id = "old").append(spoken).failed("old")
        assertEquals(listOf(spoken), old.rows)
        assertTrue(old.historySaveFailed)
        val next = SessionLiveCaptions(id = "new").append(spoken).failed("old")
        assertTrue(next.rows.isEmpty())
        assertFalse(next.historySaveFailed)
    }
}
