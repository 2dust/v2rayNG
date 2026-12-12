package com.v2ray.ang.shizuku

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.HotspotRoutingSnapshot
import com.v2ray.ang.dto.HotspotRoutingSync
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.CoreVpnService
import com.v2ray.ang.service.HevTunnelSettings
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.io.File

/** Keeps the normal core's lifecycle and the privileged tethering core synchronized. */
internal object TetheringCoreSync {
    private val coreLease = CoreTetheringLease(::onLaunchApplied)
    private var watchingShizuku = false
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recoveryLock = Any()
    private var recoveryState = TetheringRecoveryState()
    private var lastStoppingLaunchId: String? = null
    private val activeProfileId get() = coreLease.launch?.profileId.orEmpty()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (coreLease.launch == null) {
            reconcileHeldNetwork(AngApplication.application)
            return@OnBinderReceivedListener
        }
        if (transitionRecovery(TetheringRecoveryState::onBinderReceived) != TetheringRecoveryAction.RECOVER) {
            return@OnBinderReceivedListener
        }
        val launch = coreLease.launch ?: return@OnBinderReceivedListener
        LogUtil.i(AppConfig.TAG, "Shizuku restarted; recovering protected tethering")
        syncScope.launch {
            safely("recover", launch.profileId) {
                send(AngApplication.application, HotspotRoutingSync.EVENT_CORE_STARTED, launch.snapshot)
            }
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        updateRecovery(TetheringRecoveryState::onBinderDied)
    }

    // This receiver belongs to the daemon's lease, not the shorter-lived VPN service.
    private val foregroundReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra("key", 0)) {
                AppConfig.MSG_SHIZUKU_APP_FOREGROUND -> onAppForegrounded(context)
                AppConfig.MSG_SYNC_HOTSPOT_CONFIG -> synchronizeCurrentLaunch(context)
            }
        }
    }

    fun canSupplyTethering(service: Service): Boolean =
        service is CoreVpnService && service.resources.getBoolean(R.bool.shizuku_tethering_enabled)

    fun hasHeldNetwork(): Boolean = coreLease.hasHeldNetwork()

    fun onStarting() {
        safely("start-preparation") { clearCoreState() }
    }

    fun onStarted(
        service: Service,
        profileId: String,
        profileName: String,
        coreConfig: String,
        useHev: Boolean,
    ) {
        safely("start", profileId) {
            if (!canSupplyTethering(service)) return@safely
            try {
                val launch = coreLease.attach(service, profileId, createSnapshot(profileName, useHev), coreConfig)
                lastStoppingLaunchId = null
                updateRecovery(TetheringRecoveryState::onCoreStarted)
                val context = service.applicationContext
                syncScope.launch {
                    safely("publish-launch", profileId) {
                        if (coreLease.launch !== launch) return@safely
                        watchShizuku(context)
                        send(context, HotspotRoutingSync.EVENT_CORE_STARTED, launch.snapshot)
                    }
                }
            } catch (error: Throwable) {
                clearCoreState()
                throw error
            }
        }
    }

    fun onStartFailed(service: Service, detail: String) {
        safely("start-failure") {
            val launchId = coreLease.launch?.snapshot?.launchId ?: lastStoppingLaunchId
            clearCoreState()
            if (launchId != null) send(service, HotspotRoutingSync.EVENT_CORE_START_FAILED, detail = detail, previousLaunchId = launchId)
        }
    }

    fun onStopping(service: Service) {
        safely("stop") {
            val launchId = coreLease.launch?.snapshot?.launchId ?: lastStoppingLaunchId
            lastStoppingLaunchId = launchId
            clearCoreState()
            if (launchId != null) send(service, HotspotRoutingSync.EVENT_CORE_STOPPING, previousLaunchId = launchId)
        }
    }

    fun clear() {
        safely("clear") { clearCoreState() }
    }

    private fun onAppForegrounded(context: Context) {
        if (coreLease.launch == null) {
            reconcileHeldNetwork(context)
            return
        }
        val action = transitionRecovery { it.onAppForegrounded(Build.VERSION.SDK_INT, SystemClock.elapsedRealtime()) }
        if (action == TetheringRecoveryAction.RECOVER) synchronizeCurrentLaunch(context)
        if (action != TetheringRecoveryAction.REQUEST_BINDER) return

        // The SDK helper also registers a permanent receiver. Refresh only the provider's
        // reply and give it to the already registered receiver, without decoding SDK internals.
        val app = context.applicationContext
        syncScope.launch {
            runCatching {
                val provider = Uri.parse("content://${app.packageName}.shizuku")
                val reply = app.contentResolver.call(provider, ShizukuProvider.METHOD_GET_BINDER, null, Bundle())
                    ?: return@runCatching
                app.sendBroadcast(Intent(ShizukuProvider.ACTION_BINDER_RECEIVED).setPackage(app.packageName).putExtras(reply))
            }
                .onFailure { logFailure("foreground-recovery", activeProfileId, it) }
        }
    }

    private fun clearCoreState() {
        coreLease.clearLaunch()
        updateRecovery(TetheringRecoveryState::onCoreStopped)
    }

    @Synchronized
    private fun watchShizuku(context: Context) {
        val binderAvailable = runCatching { Shizuku.pingBinder() }
            .onFailure { logFailure("check-Shizuku", activeProfileId, it) }
            .getOrDefault(false)
        if (!binderAvailable) updateRecovery(TetheringRecoveryState::onBinderDied)

        if (!watchingShizuku) {
            Shizuku.addBinderReceivedListener(binderReceivedListener)
            try {
                Shizuku.addBinderDeadListener(binderDeadListener)
                ContextCompat.registerReceiver(
                    context, foregroundReceiver, IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            } catch (error: Throwable) {
                runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
                runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
                throw error
            }
            watchingShizuku = true
            // One SDK receiver for the core process, even across profile switches and timeouts.
            runCatching { ShizukuProvider.requestBinderForNonProviderProcess(context) }
                .onFailure { logFailure("request-Binder", activeProfileId, it) }
        }
    }

    fun sendCurrentSnapshot(service: Service, coreRunning: Boolean, requestId: String?) {
        val launch = coreLease.launch?.takeIf { coreRunning }
        safely("snapshot", launch?.profileId.orEmpty()) {
            service.sendBroadcast(
                Intent(AppConfig.BROADCAST_ACTION_ACTIVITY)
                    .setPackage(AppConfig.ANG_PACKAGE)
                    .putExtra("key", AppConfig.MSG_HOTSPOT_CONFIG_RESPONSE)
                    .putExtra(MessageHelper.EXTRA_REQUEST_ID, requestId)
                    .putExtra("content", launch?.snapshot ?: HotspotRoutingSnapshot())
                    .withCoreLease(coreLease.takeIf { launch != null }),
            )
        }
    }

    fun synchronizeCurrentLaunch(service: Context) {
        val context = service.applicationContext
        if (coreLease.launch == null) {
            reconcileHeldNetwork(context)
            return
        }
        syncScope.launch {
            val launch = coreLease.launch ?: return@launch
            safely("confirmed-start", launch.profileId) {
                send(context, HotspotRoutingSync.EVENT_CORE_STARTED, launch.snapshot)
            }
        }
    }

    private fun reconcileHeldNetwork(context: Context) {
        if (!coreLease.hasHeldNetwork()) return
        syncScope.launch {
            safely("reconcile-retained-route") { send(context, HotspotRoutingSync.EVENT_RECONCILE) }
        }
    }

    private fun createSnapshot(profileName: String, useHev: Boolean): HotspotRoutingSnapshot {
        val hevSettings = HevTunnelSettings.current()

        return HotspotRoutingSnapshot(
            running = true,
            vpnMode = true,
            profileName = profileName,
            useHev = useHev,
            ipv6Enabled = MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED) == true,
            vpnDnsServers = SettingsManager.getVpnDnsServers(),
            socksPort = SettingsManager.getSocksPort(),
            socksUsername = SettingsManager.getSocksUsername(),
            socksPassword = SettingsManager.getSocksPassword(),
            mtu = SettingsManager.getVpnMtu(),
            hevTcpTimeoutSeconds = hevSettings.tcpTimeoutSeconds,
            hevUdpTimeoutSeconds = hevSettings.udpTimeoutSeconds,
            hevLogLevel = hevSettings.logLevel,
            launchId = Utils.getUuid(),
        )
    }

    private fun send(
        context: Context,
        event: Int,
        snapshot: HotspotRoutingSnapshot? = null,
        detail: String = "",
        previousLaunchId: String? = null,
    ) {
        if (!context.resources.getBoolean(R.bool.shizuku_tethering_enabled)) return
        val intent = TetheringSyncIntent.fromStored(MmkvManager.decodeSettingsString(AppConfig.PREF_SHIZUKU_SYNC_TOKEN))
            ?: run {
                val launchId = snapshot?.launchId
                if (launchId != null) synchronized(recoveryLock) {
                    if (coreLease.isCurrentLaunch(launchId)) {
                        recoveryState = recoveryState.withoutPendingApply()
                    }
                }
                LogUtil.i(AppConfig.TAG, "Tethering sync event $event skipped: no active Shizuku session")
                return
            }
        val applyRequestId = snapshot?.let {
            synchronized(recoveryLock) {
                if (snapshot.launchId == null || !coreLease.isCurrentLaunch(snapshot.launchId)) return
                recoveryState = recoveryState.onLaunchSent(intent.token, snapshot.launchId, Utils::getUuid)
                recoveryState.awaitingApply?.requestId
            }
        }
        LogUtil.i(
            AppConfig.TAG,
            "Sending tethering sync event $event${snapshot?.profileName?.let { " for $it" }.orEmpty()}",
        )
        runCatching {
            context.sendRoutingSync(
                HotspotRoutingSync(intent.token, event, snapshot, detail, previousLaunchId, applyRequestId),
                coreLease.takeIf { snapshot != null || event == HotspotRoutingSync.EVENT_RECONCILE },
            )
        }.onFailure { LogUtil.e(AppConfig.TAG, "Unable to send tethering synchronization", it) }
    }

    private fun onLaunchApplied(token: String, launchId: String, applyRequestId: String) {
        synchronized(recoveryLock) {
            if (coreLease.isCurrentLaunch(launchId)) {
                recoveryState = recoveryState.onLaunchApplied(TetheringApplyRequest(token, launchId, applyRequestId))
            }
        }
    }

    private fun updateRecovery(update: (TetheringRecoveryState) -> TetheringRecoveryState) {
        synchronized(recoveryLock) { recoveryState = update(recoveryState) }
    }

    private fun transitionRecovery(
        update: (TetheringRecoveryState) -> TetheringRecoveryTransition,
    ): TetheringRecoveryAction = synchronized(recoveryLock) {
        val transition = update(recoveryState)
        recoveryState = transition.state
        transition.action
    }

    private fun safely(phase: String, profileId: String = activeProfileId, action: () -> Unit) {
        runCatching(action).onFailure { logFailure(phase, profileId, it) }
    }

    private fun logFailure(phase: String, profileId: String, error: Throwable) {
        runCatching {
            LogUtil.e(
                AppConfig.TAG,
                "Tethering sync failed: mode=shared-core phase=$phase profileId=$profileId operation=Shizuku synchronization",
                error,
            )
        }
    }
}

private class CoreTetheringLease(private val onLaunchApplied: (String, String, String) -> Unit) : ICoreTetheringLease.Stub() {
    private var connectivityManager: ConnectivityManager? = null
    private var heldTestNetwork: HeldTetheringNetwork? = null

    class Launch(
        val profileId: String,
        val snapshot: HotspotRoutingSnapshot,
        val config: String,
        val assetDirectory: File,
        val configDirectory: File,
    )

    // Publish the complete launch at once to status readers and Binder threads.
    @Volatile
    var launch: Launch? = null
        private set

    @Synchronized
    fun attach(service: Service, profileId: String, snapshot: HotspotRoutingSnapshot, coreConfig: String): Launch {
        val current = Launch(profileId, snapshot, coreConfig, File(Utils.userAssetPath(service)), service.cacheDir)
        connectivityManager = service.getSystemService(ConnectivityManager::class.java)
        launch = current
        return current
    }

    @Synchronized
    fun clearLaunch() {
        // The held test network must outlive the engine so downstreams stay fail-closed.
        launch = null
    }

    override fun isCurrentLaunch(launchId: String): Boolean = launch?.snapshot?.launchId == launchId

    override fun openEngineConfig(launchId: String): ParcelFileDescriptor {
        val current = checkNotNull(launch) { "Core routing snapshot is unavailable" }
        check(current.snapshot.launchId == launchId) { "Core launch was superseded" }
        val temporary = File.createTempFile(ENGINE_CONFIG_FILE_PREFIX, null, current.configDirectory)
        try {
            temporary.writeText(
                HotspotRoutingConfig.engineContentFromSnapshot(current.snapshot, current.config),
                Charsets.UTF_8,
            )
            return ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            // Unix keeps the opened inode alive for the Binder recipient while removing the
            // credential-bearing configuration pathname immediately.
            temporary.delete()
        }
    }

    override fun assetFingerprint(): String = assetFiles().joinToString("|") {
        "${it.name}:${it.length()}:${it.lastModified()}"
    }

    override fun listAssetFiles(): Array<String> = assetFiles().map { it.name }.toTypedArray()

    override fun openAssetFile(name: String): ParcelFileDescriptor {
        require(name.isNotBlank() && File(name).name == name) { "Invalid asset name" }
        val directory = checkNotNull(launch?.assetDirectory) { "Core asset directory is unavailable" }
        val file = File(directory, name)
        require(file.isFile) { "Core asset is unavailable: $name" }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun assetFiles(): List<File> = launch?.assetDirectory?.listFiles()
        ?.filter { it.isFile }
        ?.sortedBy { it.name }
        .orEmpty()

    @Synchronized
    override fun holdTestNetwork(network: TetheringNetworkLease) {
        val manager = connectivityManager ?: run {
            runCatching { network.tun.close() }
            error("Core network manager is unavailable")
        }
        val replacement = HeldTetheringNetwork(network, manager)
        heldTestNetwork?.release()
        heldTestNetwork = replacement
    }

    @Synchronized
    override fun releaseTestNetwork(token: String) {
        if (heldTestNetwork?.lease?.token != token) return
        heldTestNetwork?.release()
        heldTestNetwork = null
    }

    @Synchronized
    override fun duplicateTestNetwork(): TetheringNetworkLease? = heldTestNetwork?.lease?.let {
        TetheringNetworkLease(it.token, it.interfaceName, ParcelFileDescriptor.dup(it.tun.fileDescriptor))
    }

    @Synchronized
    fun hasHeldNetwork(): Boolean = heldTestNetwork != null

    override fun confirmRoutingLaunch(token: String, launchId: String, applyRequestId: String) =
        onLaunchApplied(token, launchId, applyRequestId)

    override fun reportInitialHotspotRollback(token: String, stopped: Boolean) {
        val event = if (stopped) HotspotRoutingSync.EVENT_HOTSPOT_ROLLED_BACK
        else HotspotRoutingSync.EVENT_HOTSPOT_ROLLBACK_PENDING
        AngApplication.application.sendRoutingSync(HotspotRoutingSync(token, event))
    }
}

private const val EXTRA_CORE_LEASE = "core_tethering_lease"
private const val ENGINE_CONFIG_FILE_PREFIX = "v2rayng-tethering-config-"

private fun Context.sendRoutingSync(update: HotspotRoutingSync, lease: ICoreTetheringLease? = null) = sendBroadcast(
    Intent(this, ShizukuRoutingSyncReceiver::class.java).setPackage(AppConfig.ANG_PACKAGE)
        .putExtra("content", update).withCoreLease(lease)
)

private fun Intent.withCoreLease(lease: ICoreTetheringLease?): Intent = apply {
    lease ?: return@apply
    putExtra(EXTRA_CORE_LEASE, Bundle().apply { putBinder(EXTRA_CORE_LEASE, lease.asBinder()) })
}

internal fun Intent.coreTetheringLease(): ICoreTetheringLease? =
    getBundleExtra(EXTRA_CORE_LEASE)?.getBinder(EXTRA_CORE_LEASE)
        ?.let(ICoreTetheringLease.Stub::asInterface)

internal enum class TetheringRecoveryAction {
    NONE,
    RECOVER,
    REQUEST_BINDER,
}

internal data class TetheringRecoveryTransition(
    val state: TetheringRecoveryState,
    val action: TetheringRecoveryAction = TetheringRecoveryAction.NONE,
)

internal data class TetheringApplyRequest(val token: String, val launchId: String, val requestId: String)

internal data class TetheringRecoveryState(
    val phase: Phase = Phase.STOPPED,
    val foregroundRetryAfterMillis: Long = 0,
    val awaitingApply: TetheringApplyRequest? = null,
) {
    enum class Phase { STOPPED, RUNNING, WAITING_FOR_BINDER, WAITING_FOR_APPLY }

    fun onCoreStarted() = TetheringRecoveryState(Phase.RUNNING)

    fun onCoreStopped() = TetheringRecoveryState()

    fun onBinderDied() = if (phase == Phase.STOPPED) this else TetheringRecoveryState(Phase.WAITING_FOR_BINDER)

    fun onLaunchSent(token: String, launchId: String, newRequestId: () -> String): TetheringRecoveryState {
        // Retransmission within one connection can accept a slow reply. Losing or replacing
        // the Binder clears this request, even when the session and core launch stay the same.
        val request = awaitingApply?.takeIf { it.token == token && it.launchId == launchId }
            ?: TetheringApplyRequest(token, launchId, newRequestId())
        return copy(phase = if (phase == Phase.RUNNING) Phase.WAITING_FOR_APPLY else phase, awaitingApply = request)
    }

    fun onLaunchApplied(request: TetheringApplyRequest) =
        if (awaitingApply == request) withoutPendingApply() else this

    fun withoutPendingApply() =
        if (phase == Phase.WAITING_FOR_APPLY) TetheringRecoveryState(Phase.RUNNING) else copy(awaitingApply = null)

    fun onBinderReceived() = if (phase == Phase.WAITING_FOR_BINDER) {
        TetheringRecoveryTransition(TetheringRecoveryState(Phase.WAITING_FOR_APPLY), TetheringRecoveryAction.RECOVER)
    } else TetheringRecoveryTransition(this)

    fun onAppForegrounded(sdkInt: Int, nowMillis: Long): TetheringRecoveryTransition {
        if (nowMillis < foregroundRetryAfterMillis) return TetheringRecoveryTransition(this)
        val action = when (phase) {
            Phase.WAITING_FOR_APPLY -> TetheringRecoveryAction.RECOVER
            Phase.WAITING_FOR_BINDER -> if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                TetheringRecoveryAction.REQUEST_BINDER
            } else TetheringRecoveryAction.NONE
            else -> TetheringRecoveryAction.NONE
        }
        return TetheringRecoveryTransition(
            state = if (action != TetheringRecoveryAction.NONE) {
                copy(foregroundRetryAfterMillis = nowMillis + FOREGROUND_RETRY_DELAY_MS)
            } else this,
            action = action,
        )
    }

    companion object {
        private const val FOREGROUND_RETRY_DELAY_MS = 5_000L
    }
}
