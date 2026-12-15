package com.v2ray.ang.core

import com.v2ray.ang.shizuku.CoreRestartGate
import com.v2ray.ang.shizuku.TetheringCoreLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TetheringCoreLifecycleTest {
    @Test
    fun restartWaitsForTheModeAndForNativeTeardown() = runBlocking {
        val gate = CoreRestartGate()
        var stopped = false
        val teardown = checkNotNull(TetheringCoreLifecycle.scheduleNativeStop(this, true, true, { throw it }) { stopped = true })
        assertSame(teardown, TetheringCoreLifecycle.scheduleNativeStop(this, true, true, { throw it }) {
            error("A protected stop is already in flight")
        })
        val restart = launch(start = CoroutineStart.UNDISPATCHED) { gate.awaitReady() }
        assertFalse(gate.stopObserved)
        assertFalse(restart.isCompleted)
        gate.stopped(teardown)
        assertTrue(gate.stopObserved)
        assertFalse(restart.isCompleted)
        restart.join()
        assertTrue(stopped)
    }

    @Test
    fun cancelledNativeStopFailsRestartInsteadOfAcknowledgingTeardown() = runBlocking {
        val cancelledScope = CoroutineScope(Job().apply { cancel() })
        val teardown = checkNotNull(TetheringCoreLifecycle.scheduleNativeStop(cancelledScope, true, true, { throw it }) {
            error("Cancelled stop must not reach the native core")
        })
        val gate = CoreRestartGate()
        gate.stopped(teardown)

        assertTrue(runCatching { gate.awaitReady() }.exceptionOrNull() is CancellationException)
    }

    @Test
    fun failedNativeStopFailsRestartInsteadOfAcknowledgingTeardown() = runBlocking {
        supervisorScope {
            val failure = IllegalStateException("Native teardown failed")
            val teardown = checkNotNull(TetheringCoreLifecycle.scheduleNativeStop(this, true, true, {}) { throw failure })
            val gate = CoreRestartGate()
            gate.stopped(teardown)
            val error = runCatching { gate.awaitReady() }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertEquals(failure.message, error?.message)
        }
    }
}
