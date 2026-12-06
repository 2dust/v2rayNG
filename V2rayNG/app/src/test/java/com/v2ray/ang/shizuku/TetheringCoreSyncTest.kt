package com.v2ray.ang.shizuku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class TetheringCoreSyncTest {

    @Test
    fun foregroundRecoveryCanRetryWhenNoBinderArrives() {
        val stopped = TetheringRecoveryState().onBinderDied().onBinderReceived()
        assertEquals(TetheringRecoveryAction.NONE, stopped.action)

        val waiting = TetheringRecoveryState().onCoreStarted().onBinderDied()
        assertEquals(TetheringRecoveryAction.NONE, waiting.onAppForegrounded(33, 1_000L).action)

        val requested = waiting.onAppForegrounded(34, 1_000L)
        assertEquals(TetheringRecoveryAction.REQUEST_BINDER, requested.action)
        assertEquals(TetheringRecoveryAction.NONE, requested.state.onAppForegrounded(37, 1_001L).action)

        // The provider can return without supplying a Binder. No callback clears that attempt.
        val retry = requested.state.onAppForegrounded(37, 6_000L)
        assertEquals(TetheringRecoveryAction.REQUEST_BINDER, retry.action)

        val received = retry.state.onBinderReceived()
        assertEquals(TetheringRecoveryAction.RECOVER, received.action)
        assertEquals(TetheringRecoveryAction.NONE, received.state.onBinderReceived().action)
        val replay = received.state.onAppForegrounded(33, 12_000L)
        assertEquals(TetheringRecoveryAction.RECOVER, replay.action)
        assertEquals(TetheringRecoveryAction.NONE, replay.state.onAppForegrounded(33, 12_001L).action)
        val sent = replay.state.onLaunchSent("session", "launch") { "request" }
        val acknowledged = sent.onLaunchApplied(requireNotNull(sent.awaitingApply))
        assertEquals(TetheringRecoveryAction.NONE, acknowledged.onAppForegrounded(37, 18_000L).action)
        assertEquals(TetheringRecoveryAction.NONE, requested.state.onCoreStopped().onAppForegrounded(37, 12_000L).action)
    }

    @Test
    fun anAcknowledgementFromBeforeBinderLossCannotCompleteRecovery() {
        val running = TetheringRecoveryState().onCoreStarted()
        val old = running.onLaunchSent("session", "launch") { "old" }
        val oldRequest = requireNotNull(old.awaitingApply)
        val replacement = old.onBinderDied().onBinderReceived().state
        assertSame(replacement, replacement.onLaunchApplied(oldRequest))

        val sent = replacement.onLaunchSent("session", "launch") { "replacement" }
        assertSame(sent, sent.onLaunchApplied(oldRequest))
        val retry = sent.onLaunchSent("session", "launch") { error("A replay must keep its original request") }
        assertEquals(sent.awaitingApply, retry.awaitingApply)
        assertEquals(TetheringRecoveryState.Phase.RUNNING, retry.onLaunchApplied(requireNotNull(retry.awaitingApply)).phase)
    }
}
