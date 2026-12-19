package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TranscriptDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(transcript: TranscriptEntity): Long

    // Newest first, capped so the UI never loads an unbounded list
    @Query("SELECT * FROM transcripts ORDER BY timestamp DESC LIMIT 500")
    fun getAllTranscripts(): Flow<List<TranscriptEntity>>

    @Insert
    suspend fun insertSession(session: SessionEntity)

    @Query("UPDATE translation_sessions SET endedAt = :endedAt WHERE id = :id AND endedAt IS NULL")
    suspend fun finishSession(id: String, endedAt: Long)

    @Query("SELECT s.id, s.startedAt, s.endedAt, COUNT(t.id) AS captionCount FROM translation_sessions s LEFT JOIN transcripts t ON t.sessionId = s.id GROUP BY s.id ORDER BY s.startedAt DESC, s.id")
    fun observeSessions(): Flow<List<SessionSummary>>

    @Query("SELECT * FROM transcripts WHERE sessionId = :id ORDER BY id ASC")
    fun observeSession(id: String): Flow<List<TranscriptEntity>>

    @Query("SELECT * FROM translation_sessions WHERE id = :id")
    suspend fun getExportSession(id: String): SessionEntity?

    @Query("SELECT * FROM transcripts WHERE sessionId = :id ORDER BY id ASC")
    suspend fun getExportRows(id: String): List<TranscriptEntity>

    @Query("SELECT * FROM transcripts WHERE sessionId IS NULL ORDER BY timestamp DESC, id DESC")
    fun observeLegacyCaptions(): Flow<List<TranscriptEntity>>

    @Query("DELETE FROM translation_sessions WHERE id = :id")
    suspend fun deleteSession(id: String)

    @Query("DELETE FROM transcripts")
    suspend fun clearLines()

    @Query("DELETE FROM translation_sessions")
    suspend fun clearSessions()

    @Transaction
    suspend fun clearAll() {
        clearSessions()
        clearLines()
    }

    @Query("DELETE FROM transcripts WHERE id = :id")
    suspend fun deleteById(id: Long)
}
