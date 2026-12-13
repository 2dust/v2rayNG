package com.arista.vpn.service

import android.app.Service
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CoreRootServiceTest {

    @Test
    fun coldStartPostsForegroundOnCallerThreadAndRunsCoreAndRootSetupOffMainThread() {
        val callerThread = Thread.currentThread()
        val foregroundThread = AtomicReference<Thread?>()
        val startCoreThread = AtomicReference<Thread?>()
        val rootStartThread = AtomicReference<Thread?>()
        val callOrder = Collections.synchronizedList(mutableListOf<String>())
        val setupCompleted = CountDownLatch(1)
        val stopSelfCalls = AtomicInteger(0)

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {
                foregroundThread.set(Thread.currentThread())
                callOrder.add("ensureForeground")
            },
            isCoreRunning = { false },
            startCoreLoop = {
                startCoreThread.set(Thread.currentThread())
                callOrder.add("startCoreLoop")
                // Mirror StrictMode main-thread guard: fail if called on the caller/main thread.
                Thread.currentThread() !== callerThread
            },
            startRootProxy = {
                rootStartThread.set(Thread.currentThread())
                callOrder.add("startRootProxy")
                setupCompleted.countDown()
                true
            },
            stopRootProxy = { callOrder.add("stopRootProxy") },
            stopCoreLoop = { callOrder.add("stopCoreLoop") },
            stopSelf = { stopSelfCalls.incrementAndGet() },
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        val startResult = lifecycle.onStartCommand()

        assertEquals(Service.START_STICKY, startResult)
        assertEquals(callerThread, foregroundThread.get())
        assertTrue(setupCompleted.await(5, TimeUnit.SECONDS))
        assertNotSame(callerThread, startCoreThread.get())
        assertNotSame(callerThread, rootStartThread.get())
        assertEquals(listOf("ensureForeground", "startCoreLoop", "startRootProxy"), callOrder)
        assertEquals(0, stopSelfCalls.get())

        lifecycle.onDestroy()
        assertEquals(
            listOf("ensureForeground", "startCoreLoop", "startRootProxy", "stopRootProxy", "stopCoreLoop"),
            callOrder
        )
    }

    @Test
    fun consecutiveStartsWhileSetupInFlightOrRunningDoNotDuplicateSetup() {
        val setupStarted = CountDownLatch(1)
        val releaseSetup = CountDownLatch(1)
        val setupFinished = CountDownLatch(1)
        val coreStartCalls = AtomicInteger(0)
        val rootStartCalls = AtomicInteger(0)
        val foregroundCalls = AtomicInteger(0)
        val coreRunning = AtomicBoolean(false)

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = { foregroundCalls.incrementAndGet() },
            isCoreRunning = { coreRunning.get() },
            startCoreLoop = {
                coreStartCalls.incrementAndGet()
                setupStarted.countDown()
                assertTrue(releaseSetup.await(5, TimeUnit.SECONDS))
                coreRunning.set(true)
                true
            },
            startRootProxy = {
                rootStartCalls.incrementAndGet()
                setupFinished.countDown()
                true
            },
            stopRootProxy = {},
            stopCoreLoop = { coreRunning.set(false) },
            stopSelf = {},
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())
        assertTrue(setupStarted.await(5, TimeUnit.SECONDS))

        // Second start while setup is still in flight must be deduplicated.
        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())
        releaseSetup.countDown()
        assertTrue(setupFinished.await(5, TimeUnit.SECONDS))

        // Wait for setupJob completion via onDestroy? No, test while running before destroy:
        Thread.sleep(50)
        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())

        assertEquals(3, foregroundCalls.get())
        assertEquals(1, coreStartCalls.get())
        assertEquals(1, rootStartCalls.get())

        lifecycle.onDestroy()
    }

    @Test
    fun coreStartFailureStopsServiceWithoutInstallingRootRules() {
        val stopSelfCalled = CountDownLatch(1)
        val rootStartCalls = AtomicInteger(0)
        val loggedErrors = Collections.synchronizedList(mutableListOf<String>())

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = { false },
            startRootProxy = {
                rootStartCalls.incrementAndGet()
                true
            },
            stopRootProxy = {},
            stopCoreLoop = {},
            stopSelf = { stopSelfCalled.countDown() },
            logInfo = {},
            logWarn = {},
            logError = { msg, _ -> loggedErrors.add(msg) },
        )

        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())
        assertTrue(stopSelfCalled.await(5, TimeUnit.SECONDS))
        assertEquals(0, rootStartCalls.get())
        assertTrue(loggedErrors.any { it.contains("core loop") })

        lifecycle.onDestroy()
    }

    @Test
    fun unexpectedExceptionDuringCoreStartupStopsServiceAndLogsException() {
        val stopSelfCalled = CountDownLatch(1)
        val rootStartCalls = AtomicInteger(0)
        val loggedFailure = AtomicReference<Pair<String, Throwable?>?>()

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = { throw IllegalStateException("boom") },
            startRootProxy = {
                rootStartCalls.incrementAndGet()
                true
            },
            stopRootProxy = {},
            stopCoreLoop = {},
            stopSelf = { stopSelfCalled.countDown() },
            logInfo = {},
            logWarn = {},
            logError = { msg, err -> loggedFailure.set(msg to err) },
        )

        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())
        assertTrue(stopSelfCalled.await(5, TimeUnit.SECONDS))
        assertEquals(0, rootStartCalls.get())
        assertEquals("boom", loggedFailure.get()?.second?.message)

        lifecycle.onDestroy()
    }

    @Test
    fun rootProxyFailureStopsServiceAndDestroyRemovesRulesBeforeStoppingCore() {
        val stopSelfCalled = CountDownLatch(1)
        val teardownOrder = Collections.synchronizedList(mutableListOf<String>())

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = { true },
            startRootProxy = { false },
            stopRootProxy = { teardownOrder.add("stopRootProxy") },
            stopCoreLoop = { teardownOrder.add("stopCoreLoop") },
            stopSelf = { stopSelfCalled.countDown() },
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        lifecycle.onStartCommand()
        assertTrue(stopSelfCalled.await(5, TimeUnit.SECONDS))
        lifecycle.onDestroy()

        assertEquals(listOf("stopRootProxy", "stopCoreLoop"), teardownOrder)
    }

    @Test
    fun repeatedStopAndDestroyTearDownOnceAndRejectLateStarts() {
        val setupCompleted = CountDownLatch(1)
        val teardownOrder = Collections.synchronizedList(mutableListOf<String>())
        val coreStartCalls = AtomicInteger(0)

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = {
                coreStartCalls.incrementAndGet()
                true
            },
            startRootProxy = {
                setupCompleted.countDown()
                true
            },
            stopRootProxy = { teardownOrder.add("stopRootProxy") },
            stopCoreLoop = { teardownOrder.add("stopCoreLoop") },
            stopSelf = {},
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        assertEquals(Service.START_STICKY, lifecycle.onStartCommand())
        assertTrue(setupCompleted.await(5, TimeUnit.SECONDS))

        lifecycle.requestStop()
        lifecycle.onDestroy()
        lifecycle.requestStop()
        lifecycle.onDestroy()

        assertEquals(listOf("stopRootProxy", "stopCoreLoop"), teardownOrder)
        assertEquals(Service.START_NOT_STICKY, lifecycle.onStartCommand())
        assertEquals(1, coreStartCalls.get())
    }

    @Test
    fun stopWhileCoreSetupIsInFlightSkipsRootRulesAndTearsDownAfterSetupExits() {
        val coreEntered = CountDownLatch(1)
        val releaseCore = CountDownLatch(1)
        val rootStartCalled = AtomicBoolean(false)
        val events = Collections.synchronizedList(mutableListOf<String>())

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = {
                events.add("startCoreLoop")
                coreEntered.countDown()
                assertTrue(releaseCore.await(5, TimeUnit.SECONDS))
                true
            },
            startRootProxy = {
                rootStartCalled.set(true)
                events.add("startRootProxy")
                true
            },
            stopRootProxy = { events.add("stopRootProxy") },
            stopCoreLoop = { events.add("stopCoreLoop") },
            stopSelf = { events.add("stopSelf") },
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        lifecycle.onStartCommand()
        assertTrue(coreEntered.await(5, TimeUnit.SECONDS))

        val destroyThread = Thread {
            lifecycle.requestStop()
            lifecycle.onDestroy()
        }
        destroyThread.start()

        // Teardown must wait for the in-flight setup step before cleaning up.
        Thread.sleep(50)
        assertFalse(events.contains("stopRootProxy"))

        releaseCore.countDown()
        destroyThread.join(5_000)
        assertFalse(destroyThread.isAlive)

        assertFalse(rootStartCalled.get())
        assertEquals(listOf("startCoreLoop", "stopSelf", "stopRootProxy", "stopCoreLoop"), events)
    }

    @Test
    fun onDestroyBoundsWaitWhenSetupExceedsTeardownTimeout() {
        val coreEntered = CountDownLatch(1)
        val releaseCore = CountDownLatch(1)
        val teardownOrder = Collections.synchronizedList(mutableListOf<String>())

        val lifecycle = RootServiceLifecycle(
            ioDispatcher = Dispatchers.IO,
            teardownTimeoutMs = 100L,
            ensureForeground = {},
            isCoreRunning = { false },
            startCoreLoop = {
                coreEntered.countDown()
                releaseCore.await(5, TimeUnit.SECONDS)
                true
            },
            startRootProxy = { true },
            stopRootProxy = { teardownOrder.add("stopRootProxy") },
            stopCoreLoop = { teardownOrder.add("stopCoreLoop") },
            stopSelf = {},
            logInfo = {},
            logWarn = {},
            logError = { _, _ -> },
        )

        try {
            lifecycle.onStartCommand()
            assertTrue(coreEntered.await(5, TimeUnit.SECONDS))

            val startNs = System.nanoTime()
            lifecycle.onDestroy()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)

            assertTrue(elapsedMs < 2_000, "onDestroy took ${elapsedMs}ms despite 100ms timeout")
            assertEquals(listOf("stopRootProxy", "stopCoreLoop"), teardownOrder)
        } finally {
            releaseCore.countDown()
        }
    }
}
