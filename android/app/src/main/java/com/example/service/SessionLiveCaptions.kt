package com.example.service

import com.example.data.TranscriptEntity

/** UI cache is independent of Room and does not retain audio. Keep the newest 500 visible rows. */
internal data class SessionLiveCaptions(
    val id: String? = null,
    val rows: List<TranscriptEntity> = emptyList(),
    val historySaveFailed: Boolean = false
) {
    fun append(row: TranscriptEntity): SessionLiveCaptions {
        if (id == null || row.sessionId != id || rows.any { it.id == row.id }) return this
        return copy(rows = (rows + row).takeLast(500))
    }

    fun failed(sessionId: String): SessionLiveCaptions =
        if (sessionId == id) copy(historySaveFailed = true) else this
}
