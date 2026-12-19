package com.example.data

import com.example.overlay.bilingualCaptionRows
import java.util.Locale

internal enum class ExportCaptionTrack { BILINGUAL, ORIGINAL, TRANSLATION }

/** Recorded time is recognition completion, not word/speech alignment. Cue duration is estimated. */
internal object SessionSrt {
    fun encode(session: SessionEntity, rows: List<TranscriptEntity>, track: ExportCaptionTrack): String {
        val sessionLength = session.endedAt?.let { it - session.startedAt }?.takeIf { it > 0 }
        val cues = linkedMapOf<Long, MutableList<String>>()
        var previous = 0L
        // The speech collector and translator use one FIFO for finals, and one Room collector
        // awaits each insert. Room's generated ID therefore preserves spoken order even if the
        // system wall clock changes. Timestamps only estimate where each cue is displayed.
        for (row in rows.asSequence().filter { it.sessionId == session.id }
            .sortedBy(TranscriptEntity::id).distinctBy { it.id }) {
            if (row.originalText.isBlank() && row.translatedText.isBlank()) continue
            val text = when (track) {
                ExportCaptionTrack.ORIGINAL -> lines(row.originalText)
                ExportCaptionTrack.TRANSLATION -> lines(row.translatedText).ifEmpty { listOf("（无译文）") }
                ExportCaptionTrack.BILINGUAL -> bilingualCaptionRows(row.originalText, row.translatedText, row.sourceLanguage, row.targetLanguage)
                    .flatMap { lines(it.text) }.let { if (row.translatedText.isBlank()) it + "（无译文）" else it }
            }
            if (text.isEmpty()) continue
            val recorded = (row.timestamp - session.startedAt).coerceAtLeast(0L)
            // Final audio can be decoded after Stop. Keep late flushes in their original order
            // and inside the known session, with an estimated end rather than speech precision.
            val offset = if (sessionLength != null && recorded >= sessionLength)
                (sessionLength - 2_200L).coerceAtLeast(0L) else recorded
            val start = maxOf(previous, offset)
            previous = start
            cues.getOrPut(start) { mutableListOf() }.addAll(text)
        }
        val entries = cues.entries.toList()
        return buildString {
            entries.forEachIndexed { index, cue ->
                val next = entries.getOrNull(index + 1)?.key
                val readingTime = (cue.value.sumOf { it.length.toLong() } * 55L).coerceIn(1_800L, 6_000L)
                val end = minOf(cue.key + readingTime, next ?: Long.MAX_VALUE, sessionLength ?: Long.MAX_VALUE)
                    .coerceAtLeast(cue.key + 1L)
                append(index + 1).append('\n')
                append(time(cue.key)).append(" --> ").append(time(end)).append('\n')
                cue.value.forEach { append(it).append('\n') }
                append('\n')
            }
        }
    }

    private fun lines(text: String) = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()

    private fun time(ms: Long): String = String.format(
        Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000L, ms / 60_000L % 60L, ms / 1_000L % 60L, ms % 1_000L
    )
}
