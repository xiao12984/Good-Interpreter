package com.example

import com.example.service.SequentialCapture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SequentialCaptureTest {
    @Test fun nextStartWaitsForAcceptedPcmAndPreviousFinalOnQuickStopStart() = runTest {
        val sequence = SequentialCapture()
        val accepted = Channel<String>(Channel.UNLIMITED)
        val drain = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val old = launch {
            sequence.runExclusive {
                events += "one-start"
                accepted.trySend("one-last-pcm")
                try { awaitCancellation() }
                finally {
                    withContext(NonCancellable) {
                        drain.await()
                        accepted.close()
                        for (pcm in accepted) events += pcm
                        events += "one-final"
                    }
                }
            }
        }
        runCurrent()
        old.cancel()
        val next = launch { sequence.runExclusive { events += "two-start" } }
        runCurrent()
        assertEquals(listOf("one-start"), events)
        drain.complete(Unit)
        old.cancelAndJoin()
        next.join()
        assertEquals(listOf("one-start", "one-last-pcm", "one-final", "two-start"), events)
    }
}
