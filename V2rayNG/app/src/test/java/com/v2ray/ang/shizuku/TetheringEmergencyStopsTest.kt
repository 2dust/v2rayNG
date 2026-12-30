package com.v2ray.ang.shizuku

import com.v2ray.ang.shizuku.TetheringEmergencyStops.State
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TetheringEmergencyStopsTest {
    @Test
    fun staleVerificationCannotConsumeANewerStopForTheSameType() {
        val checks = ArrayDeque<() -> Unit>()
        val replies = ArrayDeque<(Boolean) -> Unit>()
        var stopped = false
        TetheringEmergencyStops(
            requestStop = { _, reply -> replies.addLast(reply) },
            isStopped = { stopped },
            onUnconfirmed = { error("Unexpected exhaustion") },
            schedule = checks::addLast,
        ).use { stops ->
            stops.request(1)
            stopped = true
            stops.confirm(1)
            assertFalse(stops.admitStart(1) { error("An old Stop still has a pending reply") })
            replies.removeFirst()(true)
            assertTrue(stops.admitStart(1) {})
            stops.request(1)
            checks.removeFirst().invoke()
            assertEquals(1, replies.size)
            assertEquals(State.VERIFYING, stops.state(1))
        }
    }

    @Test
    fun unconfirmedStopContinuesUntilOffAndIgnoresOldReplies() {
        val checks = ArrayDeque<() -> Unit>()
        val replies = ArrayDeque<(Boolean) -> Unit>()
        val unconfirmed = mutableListOf<Int>()
        var stopped = false
        var unsafe = true
        TetheringEmergencyStops(
            requestStop = { _, reply -> replies.addLast(reply) },
            isStopped = { stopped },
            onUnconfirmed = { unconfirmed.add(it) },
            stillUnsafe = { unsafe },
            schedule = checks::addLast,
        ).use { stops ->
            stops.request(0)
            stops.request(0)
            assertEquals(1, replies.size)
            replies.removeFirst()(true)
            repeat(3) { checks.removeFirst().invoke() }
            assertEquals(2, replies.size) // Two retry requests, neither replied.
            assertTrue(stops.hasUnconfirmedStop())
            checks.removeFirst().invoke()
            assertEquals(3, replies.size)
            unsafe = false
            checks.removeFirst().invoke()
            assertFalse(stops.hasUnconfirmedStop())
            assertEquals(3, replies.size)
            assertEquals(listOf(0), unconfirmed)
            assertTrue(stops.wasAccepted(0))
            assertFalse(stops.admitStart(0) { error("Android did not confirm Off") })

            stopped = true
            stops.confirmObservedStops()
            assertTrue(stops.admitStart(0) {})
            stopped = false
            stops.request(0)
            checks.removeFirst().invoke() // stale slow retry
            replies.removeFirst()(true)
            assertFalse(stops.wasAccepted(0))
            assertEquals(State.VERIFYING, stops.state(0))
        }
    }

    @Test
    fun missingReplyExpiresWhenTheDownstreamStaysOff() {
        val checks = ArrayDeque<() -> Unit>()
        var stopped = false
        TetheringEmergencyStops(
            requestStop = { _, _ -> },
            isStopped = { stopped },
            onUnconfirmed = { error("Android confirmed Off") },
            schedule = checks::addLast,
        ).use { stops ->
            stops.request(0)
            stopped = true
            checks.removeFirst().invoke()
            assertFalse(stops.admitStart(0) {})
            while (checks.isNotEmpty()) checks.removeFirst().invoke()
            assertTrue(stops.admitStart(0) {})
        }
    }

    @Test
    fun lastReplyDoesNotLeaveUsWaitingIfOffIsNoLongerConfirmed() {
        val checks = ArrayDeque<() -> Unit>()
        val replies = ArrayDeque<(Boolean) -> Unit>()
        var stopped = false
        TetheringEmergencyStops(
            requestStop = { _, reply -> replies.addLast(reply) },
            isStopped = { stopped },
            onUnconfirmed = { error("Unexpected exhaustion") },
            schedule = checks::addLast,
        ).use { stops ->
            stops.request(0)
            stopped = true
            stops.confirmObservedStops()
            assertEquals(State.WAITING_FOR_REPLY, stops.state(0))
            assertFalse(stops.admitStart(0) { error("The previous stop still has a pending reply") })

            stopped = false
            replies.removeFirst()(true)
            assertEquals(State.VERIFYING, stops.state(0))
            assertFalse(stops.admitStart(0) {})
            checks.removeFirst().invoke()
            assertEquals(1, replies.size)

            stopped = true
            stops.confirmObservedStops()
            replies.removeFirst()(true)
            assertNull(stops.state(0))
            assertTrue(stops.admitStart(0) {})
        }
    }
}
