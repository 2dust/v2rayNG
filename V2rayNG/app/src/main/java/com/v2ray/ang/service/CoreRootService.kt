package com.v2ray.ang.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.v2ray.ang.AppConfig
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.root.RootProxyManager
import com.v2ray.ang.root.RootTproxyManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.SoftReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service for the root (system-wide) run modes. Unlike [CoreVpnService] it
 * does not use Android VpnService — traffic is routed by iptables instead
 * (see [RootProxyManager]).
 *
 * The foreground notification is posted on the main thread first, then the in-process core
 * and root routing rules are started sequentially off the main thread. On teardown the rules
 * are removed before the core stops.
 */
class CoreRootService : Service(), ServiceControl {

    private val lifecycle = RootServiceLifecycle(
        ensureForeground = { NotificationManager.ensureForeground() },
        isCoreRunning = { CoreServiceManager.isRunning() },
        startCoreLoop = { CoreServiceManager.startCoreLoop(null) },
        startRootProxy = { startRouting() },
        stopRootProxy = { stopRouting() },
        stopCoreLoop = { CoreServiceManager.stopCoreLoop() },
        stopSelf = { stopSelf() },
    )

    private enum class Engine { NONE, TUN2SOCKS, TPROXY }

    @Volatile
    private var engineStarted = Engine.NONE

    /**
     * Install the routing rules for the selected root engine.
     *
     * When TPROXY is selected but its setup fails (missing xt_TPROXY, no usable anti-loop
     * match, helper won't start), fall back to the tun2socks engine rather than leaving the
     * user with a dead connection: TPROXY's own teardown has already run, so no stale rule
     * survives into the fallback. [engineStarted] records which engine actually took, so
     * teardown removes the right one.
     */
    private fun startRouting(): Boolean {
        if (SettingsManager.isRootTproxyMode()) {
            if (RootTproxyManager.start(this)) {
                engineStarted = Engine.TPROXY
                return true
            }
            LogUtil.w(AppConfig.TAG, "StartCore-Root: TPROXY setup failed, falling back to tun2socks")
        }
        if (RootProxyManager.start(this)) {
            engineStarted = Engine.TUN2SOCKS
            return true
        }
        return false
    }

    /**
     * When setup never reported an engine (cancelled mid-flight, or a TPROXY attempt that
     * failed before the fallback ran) both teardowns run: each is idempotent, and the cost
     * of skipping the wrong one is a device left without connectivity.
     */
    private fun stopRouting() {
        when (engineStarted) {
            Engine.TPROXY -> RootTproxyManager.stop(this)
            Engine.TUN2SOCKS -> RootProxyManager.stop(this)
            Engine.NONE -> {
                RootTproxyManager.stop(this)
                RootProxyManager.stop(this)
            }
        }
        engineStarted = Engine.NONE
    }

    override fun onCreate() {
        super.onCreate()
        LogUtil.i(AppConfig.TAG, "StartCore-Root: Service created")
        CoreServiceManager.serviceControl = SoftReference(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return lifecycle.onStartCommand()
    }

    override fun onDestroy() {
        super.onDestroy()
        lifecycle.onDestroy()
    }

    override fun getService(): Service = this

    override fun startService() {
        // do nothing
    }

    override fun stopService() {
        lifecycle.requestStop()
    }

    override fun vpnProtect(socket: Int): Boolean = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun attachBaseContext(newBase: Context?) {
        val context = newBase?.let(AppLocaleManager::localizedContext)
        super.attachBaseContext(context)
    }
}

/**
 * Coordinates [CoreRootService] start/stop transitions and keeps core startup and root
 * routing setup off the main thread while preserving foreground-first and teardown invariants.
 */
internal class RootServiceLifecycle(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val teardownTimeoutMs: Long = SETUP_TEARDOWN_TIMEOUT_MS,
    private val ensureForeground: () -> Unit,
    private val isCoreRunning: () -> Boolean,
    private val startCoreLoop: () -> Boolean,
    private val startRootProxy: () -> Boolean,
    private val stopRootProxy: () -> Unit,
    private val stopCoreLoop: () -> Unit,
    private val stopSelf: () -> Unit,
    private val logInfo: (String) -> Unit = { LogUtil.i(AppConfig.TAG, it) },
    private val logWarn: (String) -> Unit = { LogUtil.w(AppConfig.TAG, it) },
    private val logError: (String, Throwable?) -> Unit = { message, error ->
        if (error != null) LogUtil.e(AppConfig.TAG, message, error) else LogUtil.e(AppConfig.TAG, message)
    },
) {
    private val stateLock = Any()
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + ioDispatcher)
    private val hasTornDown = AtomicBoolean(false)

    @Volatile
    private var isStopping = false
    private var setupJob: Job? = null

    fun onStartCommand(): Int {
        ensureForeground()
        logInfo("StartCore-Root: command received")

        synchronized(stateLock) {
            if (isStopping) {
                logWarn("StartCore-Root: start ignored while service is stopping")
                return Service.START_NOT_STICKY
            }

            if (setupJob?.isActive == true) {
                logInfo("StartCore-Root: start already in progress")
                return Service.START_STICKY
            }

            if (isCoreRunning()) {
                logInfo("StartCore-Root: Core is already running")
                return Service.START_STICKY
            }

            setupJob = serviceScope.launch {
                runSetup()
            }
        }

        return Service.START_STICKY
    }

    fun requestStop() {
        synchronized(stateLock) {
            isStopping = true
            setupJob?.cancel()
        }
        stopSelf()
    }

    fun onDestroy() {
        synchronized(stateLock) {
            isStopping = true
        }
        // Wait for any in-flight async setup to finish before tearing down. The rules are
        // installed off the main thread and can take seconds (the setup script waits for the
        // tun to appear); if a stop arrives during that window, teardown would run first and
        // the setup would then re-install the rules + tun pointing at a now-dead core,
        // blackholing all traffic until the next start/stop cycle clears it. Bound the wait
        // to avoid an ANR if su or setup hangs during traffic-leak-safe teardown.
        runBlocking {
            withTimeoutOrNull(teardownTimeoutMs) {
                serviceJob.cancelAndJoin()
            }
        }
        if (hasTornDown.compareAndSet(false, true)) {
            // Remove routing rules BEFORE stopping the core so traffic is never redirected
            // to a dead listener. Synchronous on purpose — leaving rules behind breaks the net.
            stopRootProxy()
            stopCoreLoop()
        }
    }

    private fun CoroutineScope.runSetup() {
        try {
            if (!isActive || isStopping) {
                return
            }

            if (!startCoreLoop()) {
                logError("StartCore-Root: setup failed to start core loop", null)
                stopOnSetupFailure()
                return
            }

            if (!isActive || isStopping) {
                logInfo("StartCore-Root: setup cancelled before installing root routing")
                return
            }

            if (!startRootProxy()) {
                logError("StartCore-Root: setup failed to install root routing", null)
                stopOnSetupFailure()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("StartCore-Root: setup failed unexpectedly during core startup", e)
            stopOnSetupFailure()
        }
    }

    private fun stopOnSetupFailure() {
        synchronized(stateLock) {
            if (isStopping) {
                return
            }
            isStopping = true
        }
        stopSelf()
    }

    companion object {
        internal const val SETUP_TEARDOWN_TIMEOUT_MS = 10_000L
    }
}
