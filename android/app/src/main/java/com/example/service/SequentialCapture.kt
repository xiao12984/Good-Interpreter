package com.example.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A new capture may be requested while the previous accepted PCM is still being finalized. */
internal class SequentialCapture {
    private val boundary = Mutex()
    suspend fun <T> runExclusive(captureAndDrain: suspend () -> T): T =
        boundary.withLock { captureAndDrain() }
}
