package com.v2ray.ang.shizuku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors

class TetheringUpstreamMonitorTest {
    @Test
    fun registrationFailureShutsDownTheWorkerWithoutUnregistering() {
        val worker = Executors.newSingleThreadScheduledExecutor()
        TetheringUpstreamMonitor({ null }, {}, worker).use { monitor ->
            var unregistered = false
            val failure = IllegalStateException("callback registration failed")
            val error = assertThrows(IllegalStateException::class.java) {
                monitor.register(unregister = { unregistered = true }) { throw failure }
            }
            assertSame(failure, error)
            assertTrue(worker.isShutdown)
            assertFalse(unregistered)
        }
    }

    @Test
    fun anUnknownDownstreamSnapshotDoesNotMeanAllDownstreamsAreOff() {
        TetheringUpstreamMonitor({ null }, {}, Executors.newSingleThreadScheduledExecutor()).use { monitor ->
            assertThrows(IllegalStateException::class.java) { monitor.awaitInterfaces(0) }
            monitor.onInterfacesChanged(emptyList())
            assertTrue(monitor.awaitInterfaces(0).isEmpty())
            monitor.onInterfacesChanged(null)
            assertThrows(IllegalStateException::class.java) { monitor.awaitInterfaces(0) }
        }
    }

    @Test
    fun selectedNetworkWithoutPropertiesIsNotAnAbsentUpstream() {
        val tasks = ArrayDeque<() -> Unit>()
        var name: String? = null
        val resolver = TetheringUpstreamResolver<Int>({ name }, { _, task -> tasks.addLast(task) }, {})

        resolver.selected(1)
        tasks.removeFirst()()
        assertEquals(TetheringUpstream.Awaiting, resolver.current)
        name = "testtun0"
        tasks.removeFirst()()
        assertEquals(TetheringUpstream.Resolved("testtun0"), resolver.current)

        name = null
        resolver.selected(2)
        repeat(5) { tasks.removeFirst()() }
        assertTrue(tasks.isEmpty())
        assertEquals(TetheringUpstream.Unverified, resolver.current)

        resolver.selected(null)
        tasks.removeFirst()()
        assertEquals(TetheringUpstream.Awaiting, resolver.current)
        assertTrue(tasks.isEmpty())
    }

    @Test
    fun startRequiresTheExactOwnedUpstreamAndNoInterveningRejection() {
        val expected = "testtun0"
        assertEquals(ShizukuTetheringService.RESULT_ROUTING_FAILED, TetheringUpstream.Awaiting.startResult(expected, false))
        assertEquals(ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM, TetheringUpstream.Unverified.startResult(expected, false))
        for (upstream in listOf("eth0", "testtun0, eth0", "testtun0, testtun0", "")) {
            assertEquals(ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM, TetheringUpstream.Resolved(upstream).startResult(expected, false))
        }
        val exact = TetheringUpstream.Resolved(expected)
        assertEquals(ShizukuTetheringService.RESULT_OK, exact.startResult(expected, false))
        assertEquals(ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM, exact.startResult(expected, true))
    }

    @Test
    fun persistentWrongUpstreamStopsAfterFiveRetries() {
        val wrong = ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM
        val renewals = mutableListOf<Boolean>()
        assertEquals(wrong, retryWrongUpstream(wrong, soleTarget = true) { renewals += it; wrong })
        assertEquals(listOf(false, true, false, true, false), renewals)
        assertEquals(wrong, retryWrongUpstream(wrong, soleTarget = false) { renew -> assertFalse(renew); wrong })
    }

    @Test
    fun successOrUnconfirmedCleanupEndsWrongUpstreamRetriesImmediately() {
        val wrong = ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM
        for (terminal in listOf(ShizukuTetheringService.RESULT_OK, ShizukuTetheringService.RESULT_STOP_UNCONFIRMED)) {
            val results = ArrayDeque(listOf(wrong, terminal))
            assertEquals(terminal, retryWrongUpstream(wrong, soleTarget = true) { results.removeFirst() })
            assertEquals(terminal, retryWrongUpstream(terminal, soleTarget = true) { error("Must not retry") })
        }
    }

    @Test
    fun staleResolutionCannotOverwriteReplacement() {
        val tasks = ArrayDeque<() -> Unit>()
        val resolver = TetheringUpstreamResolver<Int>(
            { if (it == 1) null else "testtun0" }, { _, task -> tasks.addLast(task) }, {},
        )
        resolver.selected(1)
        tasks.removeFirst()() // Queues a retry for network 1.
        resolver.selected(2)
        tasks.removeLast()()
        tasks.removeFirst()()
        assertEquals(TetheringUpstream.Resolved("testtun0"), resolver.current)
        assertTrue(tasks.isEmpty())
    }
}
