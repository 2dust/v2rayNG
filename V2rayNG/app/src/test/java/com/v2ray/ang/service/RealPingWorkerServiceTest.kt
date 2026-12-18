package com.v2ray.ang.service

import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.handler.InMemoryStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RealPingWorkerServiceTest {
    private val threads = ConcurrentHashMap.newKeySet<Thread>()
    // Unknown servers fail at once, without the network or the core.
    private val guids = List(500) { "missing-$it" }

    @BeforeEach
    fun clearStorage() = InMemoryStorage.clear()

    @Test
    fun `a cancelled worker sends nothing more and leaves no threads behind`() {
        val busy = CountDownLatch(1)
        val release = CountDownLatch(1)
        val results = ConcurrentHashMap.newKeySet<String>()
        val others = ConcurrentHashMap.newKeySet<RealPingEvent>()
        val worker = RealPingWorkerService(mock(), guids) { event ->
            threads += Thread.currentThread()
            if (event is RealPingEvent.Result) {
                results += event.guid
                busy.countDown()
                release.await(5, TimeUnit.SECONDS)
            } else {
                others += event
            }
        }

        worker.start()
        assertTrue(busy.await(5, TimeUnit.SECONDS))
        // Returns although every thread is still held, like one inside native code.
        worker.cancel()
        release.countDown()

        assertThreadsEnd()
        assertTrue(results.size < guids.size)
        assertEquals(emptySet<RealPingEvent>(), others)
    }

    @Test
    fun `a finished worker reports every result and leaves no threads behind`() {
        val finished = CountDownLatch(1)
        val results = ConcurrentHashMap.newKeySet<String>()
        val worker = RealPingWorkerService(mock(), guids) { event ->
            threads += Thread.currentThread()
            if (event is RealPingEvent.Result) results += event.guid
            if (event is RealPingEvent.Finish) finished.countDown()
        }

        worker.start()

        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(guids.toSet(), results)
        assertThreadsEnd()
    }

    private fun assertThreadsEnd() {
        threads.forEach { it.join(5_000) }
        assertEquals(emptyList<Thread>(), threads.filter(Thread::isAlive))
    }
}
