package com.v2ray.ang.shizuku

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Fences main-core launches that can publish a tethering lease, and orders protected restarts.
 * Android service resources and the native core remain owned by CoreServiceManager.
 */
internal object TetheringCoreLifecycle {
    private val launchLock = Any()
    private val nativeLock = ReentrantLock()
    // Owned by launchLock; native work may outlive the launch that admitted it.
    private var launchEpoch = 0L
    private var pendingStop: Deferred<Unit>? = null
    private val restartScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingRestart: Restart? = null

    private class Restart(val service: Service, val unregister: (String) -> Unit) {
        val gate = CoreRestartGate()
        var stopRequested = false
        lateinit var job: Job
    }

    fun <T> withLaunchLock(action: () -> T): T = synchronized(launchLock, action)

    fun receiverContext(service: Service): Context =
        if (TetheringCoreSync.canSupplyTethering(service) || TetheringCoreSync.hasHeldNetwork()) service.applicationContext else service

    fun runLaunch(service: Service, permit: () -> Boolean, reload: Boolean = false, run: (Long?) -> Boolean): Boolean {
        // Tethering can be enabled on a running VPN. Fence its launch before it can publish
        // the snapshot, not only when a tethering token already exists.
        val suppliesTethering = TetheringCoreSync.canSupplyTethering(service)
        if (suppliesTethering && !nativeLock.tryLock()) return false
        try {
            val attempt = synchronized(launchLock) {
                // Native teardown from a protected VPN can outlive an Android service.
                if (pendingStop?.isCompleted == false || !permit()) return false
                if (!suppliesTethering) return@synchronized null
                if (reload) {
                    TetheringCoreSync.onStopping(service)
                } else {
                    cancelPendingRestart()
                    TetheringCoreSync.onStarting()
                }
                ++launchEpoch
            }
            return run(attempt)
        } finally {
            if (suppliesTethering) nativeLock.unlock()
        }
    }

    fun requireCurrent(attempt: Long?, action: () -> Unit) {
        check(ifCurrent(attempt, action)) { "Core launch was superseded" }
    }

    fun ifCurrent(attempt: Long?, action: () -> Unit): Boolean = synchronized(launchLock) {
        if (attempt != null && attempt != launchEpoch) return@synchronized false
        action()
        true
    }

    fun clearLaunch() = synchronized(launchLock) {
        launchEpoch++
        TetheringCoreSync.clear()
    }

    // Called in the manager's stop transaction, before releasing its network/core resources.
    fun onStopping(service: Service): Boolean {
        if (TetheringCoreSync.canSupplyTethering(service)) {
            launchEpoch++
            TetheringCoreSync.onStopping(service)
            return true
        }
        return pendingRestart?.service === service
    }

    // A protected restart keeps the receiver registered so a later Stop can still cancel it.
    fun onStopped(service: Service, teardown: Deferred<Unit>?): Boolean {
        val restart = pendingRestart?.takeIf { it.service === service } ?: return false
        restart.gate.stopped(teardown)
        return true
    }

    fun scheduleNativeStop(
        scope: CoroutineScope,
        coreRunning: Boolean,
        waitForStop: Boolean,
        onFailure: (Throwable) -> Unit,
        stopCore: () -> Unit,
    ): Deferred<Unit>? = synchronized(launchLock) {
        pendingStop?.takeUnless { it.isCompleted }?.let { return@synchronized it }
        if (!coreRunning && !(waitForStop && nativeLock.isLocked)) return@synchronized null

        val stoppingEpoch = launchEpoch
        val stop = scope.async(start = CoroutineStart.LAZY) {
            nativeLock.withLock {
                // An ordinary Stop queued before a mode switch must not kill the newer VPN.
                if (waitForStop || synchronized(launchLock) { stoppingEpoch == launchEpoch }) stopCore()
            }
        }
        // Publish before starting. The job itself reports failure or cancellation, even if
        // cancelled before the native call, so neither can acknowledge a protected restart.
        if (waitForStop) pendingStop = stop
        stop.invokeOnCompletion { error ->
            synchronized(launchLock) {
                if (pendingStop === stop) pendingStop = null
            }
            if (error != null && error !is CancellationException) onFailure(error)
        }
        stop.start()
        stop.takeIf { waitForStop }
    }

    fun restartIfNeeded(
        control: ServiceControl,
        reply: BroadcastReceiver.PendingResult,
        profileId: String,
        unregister: (String) -> Unit,
    ): Boolean {
        val service = control.getService()
        // Proxy/root normally restart as upstream does. Wait only if returning to a VPN
        // while a protected session still holds its dead TUN.
        if (!TetheringCoreSync.canSupplyTethering(service) &&
            !(SettingsManager.isVpnMode() && TetheringCoreSync.hasHeldNetwork())
        ) return false

        synchronized(launchLock) {
            if (pendingRestart != null) {
                reply.finish()
                return true
            }
            val restart = Restart(service, unregister)
            pendingRestart = restart
            restart.job = restartScope.launch(start = CoroutineStart.LAZY) {
                try {
                    synchronized(launchLock) {
                        if (pendingRestart !== restart) return@launch
                        restart.stopRequested = true
                    }
                    control.stopService()
                    delay(500L)
                    // The Android shutdown grace period does not prove the old core is gone.
                    check(withTimeoutOrNull(8_000L) {
                        restart.gate.awaitReady()
                        true
                    } == true) {
                        "Timed out waiting for core teardown"
                    }
                    synchronized(launchLock) {
                        if (pendingRestart === restart) LauncherManager.startService(service.applicationContext)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    LogUtil.e(
                        AppConfig.TAG,
                        "Core lifecycle failure: mode=${service.javaClass.simpleName} phase=restart " +
                            "profileId=$profileId operation=wait for teardown",
                        error,
                    )
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, error.message.orEmpty())
                }
            }
            restart.job.invokeOnCompletion {
                synchronized(launchLock) {
                    if (pendingRestart === restart) {
                        pendingRestart = null
                        if (restart.gate.stopObserved) unregister("restart")
                    }
                }
                reply.finish()
            }
            restart.job.start()
        }
        return true
    }

    fun cancelPendingRestart(): Boolean = synchronized(launchLock) {
        val restart = pendingRestart ?: return@synchronized false
        pendingRestart = null
        restart.job.cancel()
        if (restart.gate.stopObserved) restart.unregister("cancel-restart")
        restart.stopRequested
    }
}

/** The mode reports Stop first; asynchronous native teardown may finish later. */
internal class CoreRestartGate {
    private val stopped = CompletableDeferred<Deferred<Unit>?>()
    val stopObserved: Boolean get() = stopped.isCompleted

    fun stopped(teardown: Deferred<Unit>?) {
        stopped.complete(teardown)
    }

    suspend fun awaitReady() {
        stopped.await()?.await()
    }
}
