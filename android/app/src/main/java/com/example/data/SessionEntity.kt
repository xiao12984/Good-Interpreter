package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "translation_sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val startedAt: Long,
    val endedAt: Long? = null
)

data class SessionSummary(
    val id: String,
    val startedAt: Long,
    val endedAt: Long?,
    val captionCount: Int
)
