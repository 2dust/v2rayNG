package com.v2ray.ang.shizuku

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.service.TProxyService
import go.Seq
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import rikka.shizuku.Shizuku
import rikka.shizuku.SystemServiceHelper
import java.io.File
import java.io.RandomAccessFile
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Privileged Shizuku process that controls Android tethering and owns its proxy upstream.
 *
 * Android's TestNetworkManager creates a real kernel TUN without root when called by the shell
 * UID. TetheringManager is then told to prefer test networks, so Android's Wi-Fi/USB DHCP,
 * forwarding, NAT and DNS machinery sends client traffic into that TUN. A process-local HEV
 * instance consumes the TUN through v2rayNG's SOCKS inbound, or a second Xray controller consumes
 * it using a configuration derived from the running core.
 *
 * Selecting a preferred test network and starting a tethering downstream are separate Android
 * operations. During that gap, especially while Wi-Fi changes from station to access-point mode,
 * Tethering may briefly choose a physical default network. Every downstream start is therefore
 * treated as provisional until Android reports only the owned test TUN as its actual upstream.
 * Any other non-empty upstream is stopped immediately, keeping the feature fail-closed.
 */
@Keep
class ShizukuTetheringService(context: Context) : IShizukuTetheringService.Stub() {

    // The UserService runs as shell, and framework permission checks also require shell package
    // attribution. The ordinary app context is retained only for the embedded Xray runtime.
    private val executor = Executor { command -> command.run() }
    private val appContext = context.applicationContext
    private val shellContext = ShellContextCompat.create(context)
    private val tetheringManager = if (usesPublicTetheringApi()) {
        TetheringApi36.getManager(shellContext)
    } else {
        // API 33-35 do not expose the typed service lookup. Delete this string lookup together with
        // TetheringPlatformCompat when the feature's minimum supported API becomes 36.
        requireNotNull(shellContext.getSystemService(TETHERING_SERVICE)) {
            "TetheringManager is unavailable"
        }
    }
    private val connectivityManager = requireNotNull(
        shellContext.getSystemService(ConnectivityManager::class.java)
    ) { "ConnectivityManager is unavailable" }
    // Serialize lifecycle work under one monitor so profile changes and user toggles cannot
    // interleave. Only listener registration and emergency downstream stops bypass this lock.
    // This state describes our routing engine, not whether Android's hotspot or USB is enabled.
    // ACTIVE owns an engine and TUN; WAITING retains the TUN with the engine stopped so clients
    // cannot fall back to a direct connection. Status reads use the same lock as setup and teardown,
    // so report their outcomes here; the UI owns progress for its in-flight operations.
    // ERROR does not imply cleanup: a failed downstream stop must retain its protected route.
    // Resource ownership (routingSession/route), rather than ERROR alone, determines whether
    // the UI must still offer Stop. DISABLED is reached after protected downstreams are stopped
    // and our routing resources are released.
    private var routingState = ROUTING_STATE_DISABLED
    private var routingProfileName = ""
    @Volatile private var routingSession: RoutingSession? = null
    private enum class RoutingIntent {
        FRESH, IDLE, RECOVERY_PENDING, RECOVERY_ROLLED_BACK, MANAGED, STOP_PENDING, DESTROYING, EXITING;

        val retryingRecovery get() = this == RECOVERY_PENDING || this == RECOVERY_ROLLED_BACK
    }

    private var routingIntent = RoutingIntent.FRESH
    @Volatile private var route: RouteHold? = null
    private var ownsTestPreference = false
    private val upstreamMonitorOwner = lazy { createUpstreamMonitor() }
    private val upstreamMonitor by upstreamMonitorOwner
    private val upstreamRejections = AtomicLong()
    // Both lifecycle operations and emergency callbacks report warnings here. A successful retry
    // clears only its downstream type, preserving failures for other restored downstreams.
    private val wrongUpstreamWarningTypes = AtomicInteger()
    // Lifecycle events belong to this privileged process, not a UI BroadcastReceiver's timeout.
    private val coreUpdates = Executors.newSingleThreadScheduledExecutor { command ->
        Thread(command, "TetheringCoreUpdates").apply { isDaemon = true }
    }
    private var engineHealthCheck: ScheduledFuture<*>? = null
    private var deferredRestore: DeferredTetheringRestore? = null
    private var restoreWarning = RESULT_OK
    private val statusListener = AtomicReference<ITetheringStatusListener?>()
    private var nativeController: CoreController? = null
    private var hevConfigFile: ParcelFileDescriptor? = null
    // Tethering callbacks can acknowledge a start before the downstream appears in the active
    // type list. Retain that in-flight intent so concurrent shutdown and failed-start cleanup
    // still issue stopTethering instead of mistaking the downstream for already stopped.
    @Volatile private var startingTetheringTypes = 0
    @Volatile private var stoppingTetheringTypes = 0
    private val pendingTetheringTypes get() = startingTetheringTypes or stoppingTetheringTypes
    private val observedTetheringTypes get() = upstreamMonitor.currentInterfaces?.let(::tetheringTypeMask)
    private val emergencyStops = TetheringEmergencyStops(
        requestStop = ::requestEmergencyStop,
        isStopped = { type ->
            val active = observedTetheringTypes
            val bit = tetheringTypeBit(type)
            active != null && active and bit == 0 && startingTetheringTypes and bit == 0
        },
        onUnconfirmed = { Log.e(TAG, "Emergency stop remains unconfirmed for tethering type $it") },
        stillUnsafe = { !upstreamMonitor.upstream.matches(testInterfaceName) },
    )
    @Volatile private var coreLifetime: LifetimeWatch? = null
    private var stagedAssets: Map<String, String?>? = null

    private val routingActive: Boolean
        get() = routingState == ROUTING_STATE_ACTIVE_HEV ||
            routingState == ROUTING_STATE_ACTIVE_NATIVE

    private val testInterfaceName: String?
        get() = route?.interfaceName

    private sealed interface RouteHold {
        val token: String
        val interfaceName: String
        val retainedOwner: ICoreTetheringLease? get() = null
        fun release()

        class Local(
            override val token: String,
            val handle: TestNetworkHandle,
            val dnsServers: List<String>,
            val ipv6Enabled: Boolean,
        ) : RouteHold {
            override val interfaceName get() = handle.interfaceName
            override fun release() = handle.release()
        }

        class Borrowed(val hold: HeldTetheringNetwork, override val retainedOwner: ICoreTetheringLease) : RouteHold {
            override val token get() = hold.lease.token
            override val interfaceName get() = hold.lease.interfaceName
            override fun release() = hold.release()
        }

        // Taking our own duplicate failed. The daemon still owns the hold until Stop is proven.
        class CoreOnly(
            override val token: String,
            override val interfaceName: String,
            override val retainedOwner: ICoreTetheringLease,
        ) : RouteHold {
            override fun release() = Unit
        }
    }

    private class RoutingSession(
        val token: String,
        val xudpKey: String,
        // Used for shutdown if Android cannot report its current downstreams, never for resume.
        @Volatile var lastKnownTetheringTypes: Int,
        // Only downstreams that we actually stopped to replace the protected network.
        var restoreAfterRebuild: Int = 0,
        var appliedLaunchId: String? = null,
        var pendingWifiStart: Boolean,
    ) {
        val mode = TetheringMode.fromSessionToken(token)
        val pendingRestoreTypes: Int
            get() = restoreAfterRebuild or if (pendingWifiStart) tetheringTypeBit(TETHERING_TYPE_WIFI) else 0
    }

    private data class LifetimeWatch(
        val lease: ICoreTetheringLease,
        val binder: IBinder,
        val recipient: IBinder.DeathRecipient,
    ) {
        fun unlink() {
            runCatching { binder.unlinkToDeath(recipient, 0) }
        }
    }

    /** Owns the UserService side of one test-network TUN. */
    private class TestNetworkHandle(
        val manager: Any,
        val tun: ParcelFileDescriptor,
        val interfaceName: String,
        private val connectivityManager: ConnectivityManager,
        val networkLifetimeToken: IBinder,
    ) {
        private val published = CountDownLatch(1)
        var network: Network? = null
            private set

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                // Android delivers these after onAvailable; a synchronous lookup there can be stale.
                if (properties.interfaceName == interfaceName) {
                    this@TestNetworkHandle.network = network
                    published.countDown()
                }
            }
        }

        fun awaitPublished(): Boolean =
            published.await(TEST_NETWORK_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        fun release() {
            runCatching { connectivityManager.unregisterNetworkCallback(callback) }
            network?.let { publishedNetwork ->
                runCatching {
                    manager.javaClass.getMethod("teardownTestNetwork", Network::class.java)
                        .invoke(manager, publishedNetwork)
                }.onFailure { Log.w(TAG, "Unable to tear down test network", it) }
            }
            runCatching { tun.close() }
        }
    }

    private fun getActiveTetheringTypes(): Int =
        getTetheredInterfaces()?.let(::tetheringTypeMask) ?: TETHERING_TYPES_UNKNOWN

    private fun tetheringTypeMask(interfaces: List<ActiveTetheringInterface>): Int {
        return interfaces.fold(0) { mask, item -> mask or tetheringTypeBit(item.type) }
    }

    private fun ipv6TetheringTypeMask(interfaces: List<ActiveTetheringInterface>): Int {
        return interfaces.fold(0) { mask, item ->
            if (hasDelegatedIpv6Prefix(item.name)) mask or tetheringTypeBit(item.type) else mask
        }
    }

    private fun getTetheredInterfaces(): List<ActiveTetheringInterface>? {
        // One registration serves status, lifecycle postconditions and emergency shutdown.
        // Only the first read waits for Android's initial snapshot; later reads are in-memory.
        return runCatching { upstreamMonitor.awaitInterfaces(CALLBACK_TIMEOUT_SECONDS) }
            .onFailure { Log.e(TAG, "Unable to read tethering state", it) }
            .getOrNull()
    }

    /**
     * Android assigns a local DNS address from the delegated upstream /64 to each downstream.
     * Its presence on that real Wi-Fi or USB interface means Router Advertisement setup has
     * completed; checking the test TUN itself would only prove that IPv6 was requested.
     */
    private fun hasDelegatedIpv6Prefix(interfaceName: String): Boolean {
        val prefix = TETHERING_IPV6_PREFIX ?: return false
        val addresses = NetworkInterface.getByName(interfaceName)?.inetAddresses ?: return false
        return addresses.asSequence().any(prefix::contains)
    }

    private fun currentRoutingStateLocked(): Int {
        if (routingActive && !isRoutingReadyLocked()) {
            val engine = if (routingState == ROUTING_STATE_ACTIVE_HEV) "HEV" else "Native Xray"
            setRoutingError("$engine tethering engine stopped unexpectedly")
        }
        return routingState
    }

    private fun currentRoutingDetailLocked(upstreamInterface: String): String {
        // The shell process keeps platform diagnostics in English for logs. Expose only live
        // interface/profile data; the app maps error states and result codes to localized text.
        if (!routingActive && routingState != ROUTING_STATE_WAITING) return ""
        return listOf(upstreamInterface, routingProfileName).filter(String::isNotBlank).joinToString(" · ")
    }

    private fun consumeWarningLocked(): Int {
        // Keep the actionable warning visible until Android confirms Off. Only then can
        // we tell the user that the unsafe connection was cancelled.
        if (emergencyStops.hasUnconfirmedStop()) return RESULT_UNSAFE_DOWNSTREAM
        if (wrongUpstreamWarningTypes.getAndSet(0) != 0) return RESULT_UNPROTECTED_UPSTREAM
        return restoreWarning.also { restoreWarning = RESULT_OK }
    }

    override fun getStatus(includeIpv6: Boolean): TetheringStatusSnapshot {
        val interfaces = getTetheredInterfaces()
        val activeTypes = interfaces?.let(::tetheringTypeMask) ?: TETHERING_TYPES_UNKNOWN
        val ipv6Types = if (includeIpv6 && interfaces != null) {
            runCatching { ipv6TetheringTypeMask(interfaces) }
                .onFailure { Log.e(TAG, "Unable to read tethered IPv6 state", it) }
                .getOrDefault(TETHERING_TYPES_UNKNOWN)
        } else {
            TETHERING_TYPES_UNKNOWN
        }
        return synchronized(this) {
            // The displayed interface and protection check must use the same observation.
            val upstream = upstreamMonitor.upstream
            val upstreamInterface = (upstream as? TetheringUpstream.Resolved)?.interfaceName.orEmpty()
            TetheringStatusSnapshot(
                routingState = currentRoutingStateLocked(),
                routingDetail = currentRoutingDetailLocked(upstreamInterface),
                activeTetheringTypes = activeTypes,
                ipv6TetheringTypes = ipv6Types,
                warning = consumeWarningLocked(),
                mode = routingSession?.mode ?: route?.token?.let { TetheringMode.fromSessionToken(it) }
                    ?: TetheringMode.USB.takeIf {
                        routingIntent == RoutingIntent.STOP_PENDING || routingIntent == RoutingIntent.DESTROYING || ownsRoutingLocked()
                    },
                upstreamMatchesTestTun = upstream.matches(testInterfaceName),
                hotspotStartQueued = routingSession?.pendingWifiStart == true,
            )
        }
    }

    override fun setStatusListener(listener: ITetheringStatusListener?) {
        // Listener registration must never wait for the routing lifecycle monitor. The UI also
        // unregisters through this one-way Binder call while its ViewModel is being cleared.
        statusListener.set(listener)
    }

    @Synchronized
    override fun startRouting(
        useHev: Boolean,
        profileName: String,
        dnsServers: Array<out String>,
        ipv6Enabled: Boolean,
        xudpKey: String,
        syncToken: String,
        launchId: String,
        coreLease: ICoreTetheringLease,
    ): Int = startRoutingLocked(
        HotspotRoutingParameters(launchId, useHev, profileName, dnsServers.toList(), ipv6Enabled, xudpKey),
        syncToken, coreLease,
    )

    private fun startRoutingLocked(
        parameters: HotspotRoutingParameters,
        syncToken: String,
        coreLease: ICoreTetheringLease,
        recovering: Boolean = false,
    ): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return RESULT_ROUTING_FAILED
        if (syncToken.isBlank()) {
            Log.e(TAG, "Tethering synchronization token is empty")
            return RESULT_INVALID_SESSION
        }
        // Reject duplicate starts before changing any resource owned by the existing session.
        if (routingIntent != RoutingIntent.FRESH && routingIntent != RoutingIntent.IDLE &&
            !(recovering && routingIntent.retryingRecovery && (routingSession?.token ?: route?.token) == syncToken)
        ) return RESULT_ALREADY_ACTIVE
        val activeTypes = getActiveTetheringTypes()
        if (activeTypes < 0) {
            setRoutingError("Unable to determine active tethering before enabling its protected route")
            return RESULT_ROUTING_FAILED
        }
        // After an APK replacement or reboot, a saved hotspot token may be all that
        // remains. Do not turn it into a checked switch with no hotspot to restore.
        if (recovering && routingIntent == RoutingIntent.FRESH && activeTypes == 0 &&
            TetheringMode.fromSessionToken(syncToken) == TetheringMode.HOTSPOT
        ) {
            val held = coreLease.duplicateTestNetwork()
            if (held == null) {
                coreLease.reportInitialHotspotRollback(syncToken, true)
                routingIntent = RoutingIntent.IDLE
                notifyStatusChanged()
                return RESULT_OK
            }
            held.tun.close()
        }
        val launchId = parameters.launchId
        val engineConfig = runCatching {
            readEngineConfig(coreLease, launchId)
        }.getOrElse {
            setRoutingError(rootCauseMessage(it))
            return RESULT_ROUTING_FAILED
        }
        val launchConfig = HotspotRoutingLaunchConfig(parameters, engineConfig)
        val newSession = routingSession ?: RoutingSession(
            token = syncToken,
            xudpKey = parameters.xudpKey,
            lastKnownTetheringTypes = activeTypes,
            // A fresh recovery restores observed downstreams, not a hotspot the user may
            // already have turned off in Android settings.
            pendingWifiStart = !recovering && TetheringMode.fromSessionToken(syncToken) == TetheringMode.HOTSPOT,
        )

        // A CoreOnly route is protected by its original daemon. Keep that watch until
        // Android confirms shutdown; merely binding another daemon does not transfer the TUN.
        val watchAfterCleanup = needsCleanupBeforeWatching(coreLease)
        try {
            if (!watchAfterCleanup) watchCoreLifetimeLocked(coreLease)
        } catch (error: Throwable) {
            setRoutingError(rootCauseMessage(error))
            return RESULT_ROUTING_FAILED
        }
        routingSession = newSession
        // Until a route is committed, a failed automatic recovery can retry; a failed manual
        // start that still holds the old route must finish stopping it first.
        routingIntent = if (recovering) RoutingIntent.RECOVERY_PENDING else RoutingIntent.STOP_PENDING
        try {
            // A replacement UserService cannot use the old TUN to run an engine, but must be
            // able to retain it if stopping the old downstreams fails and the core later dies.
            if (route == null) route = coreLease.duplicateTestNetwork()?.let { borrowRoute(it, coreLease) }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to retain the previous protected network during adoption", error)
        }
        // The borrowed lease may be the only remaining owner of the previous TUN.
        // If Android cannot confirm shutdown, keep it and expose Stop for another try.
        if (stopActiveTetheringLocked(rememberStopped = newSession) != RESULT_OK) {
            setRoutingError("Unable to stop tethering before replacing its protected route")
            return RESULT_STOP_PENDING
        }

        val requireCurrent = { requireCurrentLaunch(coreLease, launchId) }
        try {
            createRoutingLocked(launchConfig, requireCurrent, coreLease.takeIf { watchAfterCleanup })
        } catch (_: SupersededCoreLaunch) {
            // createRoutingLocked only checks launch freshness after publishing the TUN.
            return waitForReplacementLaunchLocked(newSession)
        } catch (error: Throwable) {
            // The old downstreams were confirmed stopped. createRoutingLocked owns rollback.
            return failRouteCreationLocked(error, recovering)
        }

        // The route is committed. Unexpected restore errors must leave a stoppable session.
        routingIntent = RoutingIntent.MANAGED
        newSession.appliedLaunchId = launchId
        return try {
            restoreOrDeferLocked(newSession, requireCurrent) { launchConfig }?.let { failedTypes ->
                finishRestoreLocked(newSession, failedTypes, synchronous = !recovering)
            } ?: if (newSession.pendingWifiStart) RESULT_WAITING_FOR_CORE else RESULT_OK
        } catch (_: SupersededCoreLaunch) {
            waitForReplacementLaunchLocked(newSession)
        } catch (error: RouteRenewalFailed) {
            failRouteCreationLocked(error, recovering)
        } catch (error: Throwable) {
            failRoutingSynchronizationLocked(error)
            if (newSession.pendingWifiStart) RESULT_WAITING_FOR_CORE else RESULT_OK
        }
    }

    private fun waitForReplacementLaunchLocked(session: RoutingSession): Int {
        routingIntent = RoutingIntent.MANAGED
        pauseForCoreRestartLocked(session, "Main core changed during tethering setup")
        return if (session.pendingWifiStart) RESULT_WAITING_FOR_CORE else RESULT_OK
    }

    private fun failRouteCreationLocked(error: Throwable, recovering: Boolean): Int {
        // A retry of this enabled token must remember only the downstreams we stopped.
        // Explicit Stop still clears it, and must not admit a delayed recovery afterward.
        if (!recovering) routingSession = null
        // Only called after Android confirmed shutdown and setup released the attempted route.
        routingIntent = if (recovering) RoutingIntent.RECOVERY_ROLLED_BACK else RoutingIntent.IDLE
        clearCoreLifetimeWatchLocked()
        val detail = rootCauseMessage(error)
        Log.e(TAG, "Unable to start v2rayNG tethering routing: $detail", error)
        setRoutingError(detail)
        if (recovering && error is RouteRenewalFailed) restoreWarning = RESULT_ROUTING_FAILED
        return RESULT_ROUTING_FAILED
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createRoutingLocked(
        config: HotspotRoutingLaunchConfig,
        requireCurrentLaunch: () -> Unit,
        replacementAfterCleanup: ICoreTetheringLease? = null,
    ) {
        cleanupRouting()
        Log.i(TAG, "Creating Android test-network TUN")

        try {
            replacementAfterCleanup?.let(::watchCoreLifetimeLocked)
            setPreferTestNetworks(true)
            val handle = createTestNetwork(config.parameters.dnsServers, config.parameters.ipv6Enabled)
            startRoutingEngineLocked(config, handle.tun, requireCurrentLaunch)
        } catch (error: SupersededCoreLaunch) {
            // The published TUN is usable, even though only a newer launch may start its engine.
            throw error
        } catch (error: Throwable) {
            // A partially published test network is not useful for recovery. Release it here so
            // callers always see either a complete protected route or no route at all.
            cleanupRouting()
            throw error
        }
    }

    @Synchronized
    override fun stopRouting(): Int = shutdownRoutingLocked()

    private fun shutdownRoutingLocked(exitAfterStop: Boolean = false): Int {
        val previous = routingIntent
        if (previous == RoutingIntent.EXITING) return RESULT_OK
        val exiting = exitAfterStop || previous == RoutingIntent.DESTROYING
        // An idle service must leave unrelated Android tethering alone on destruction. An
        // interrupted recovery can skip stopping only if it previously proved and finished rollback.
        val idleDestroy = exiting && (previous == RoutingIntent.FRESH || previous == RoutingIntent.IDLE) && !ownsRoutingLocked()
        deferredRestore = null
        routingIntent = if (exiting) RoutingIntent.DESTROYING else RoutingIntent.STOP_PENDING
        val tetheringResult = if (idleDestroy || previous == RoutingIntent.RECOVERY_ROLLED_BACK) RESULT_OK else stopActiveTetheringLocked()
        if (tetheringResult != RESULT_OK) {
            stopRoutingEngineLocked()
            setRoutingError("Unable to disable tethering safely before removing its protected route")
            notifyStatusChanged()
            return tetheringResult
        }
        Log.i(TAG, "Stopping v2rayNG tethering routing")
        cleanupRouting()
        routingSession = null
        clearCoreLifetimeWatchLocked()
        routingIntent = if (exiting) RoutingIntent.EXITING else RoutingIntent.IDLE
        routingState = ROUTING_STATE_DISABLED
        restoreWarning = RESULT_OK
        notifyStatusChanged()
        if (exiting) finishDestroy()
        return RESULT_OK
    }

    private fun ownsRoutingLocked(): Boolean =
        routingSession != null || route != null || pendingTetheringTypes != 0

    @Synchronized
    override fun reconcileRouting(syncToken: String, stopping: Boolean, retainPaused: Boolean, coreLease: ICoreTetheringLease?): Int {
        // A completed shutdown must not adopt a new lease while its process is exiting.
        if (syncToken.isBlank() || routingIntent == RoutingIntent.EXITING) return RECONCILE_PENDING
        val existingToken = routingSession?.token ?: route?.token
        if (existingToken != null && existingToken != syncToken && !(stopping && route?.token == syncToken)) {
            return RECONCILE_PENDING
        }
        if (!stopping && routingIntent == RoutingIntent.MANAGED && existingToken == syncToken) return RECONCILE_ENABLED
        if (retainPaused && routingIntent != RoutingIntent.FRESH) return RECONCILE_PENDING

        if (!ownsRoutingLocked()) {
            // An idle service cannot tell whether a dead predecessor left a daemon-held TUN.
            // Never stop unrelated Android tethering based only on a persisted token.
            if (coreLease == null) return RECONCILE_PENDING
            val held = coreLease.duplicateTestNetwork() ?: return RECONCILE_CLEARED
            if (held.token != syncToken) {
                held.tun.close()
                return RECONCILE_CLEARED
            }
            route = borrowRoute(held, coreLease)
            runCatching { watchCoreLifetimeLocked(coreLease) }
                .onFailure { Log.w(TAG, "Unable to watch the lease during tethering cleanup", it) }
            if (retainPaused && route is RouteHold.Borrowed) {
                // A stopped VPN daemon is eligible for eviction. Keep our own copy and observe
                // Android now, even if the user never restarts the VPN. The next launch rebuilds
                // the route through normal recovery, without starting an engine here.
                routingIntent = RoutingIntent.RECOVERY_PENDING
                routingState = ROUTING_STATE_WAITING
                if (getActiveTetheringTypes() >= 0) {
                    stopUnprotectedDownstreams()
                    notifyStatusChanged()
                    return RECONCILE_ENABLED
                }
            }
            if (route is RouteHold.CoreOnly &&
                (coreLifetime?.binder !== coreLease.asBinder() || !coreLease.asBinder().isBinderAlive)
            ) {
                // No local hold and no death watch: request Stop immediately, even if the
                // normal cleanup below must wait for Android to publish its downstreams.
                requestEmergencyDownstreamStops((observedTetheringTypes ?: 0) or pendingTetheringTypes)
            }
            // If watching failed because the daemon died, the local duplicate still protects
            // clients. Carry on with shutdown without borrowing from an unrelated session.
        }
        return if (stopRouting() == RESULT_OK) RECONCILE_CLEARED else RECONCILE_PENDING
    }

    private fun stopActiveTetheringLocked(
        activeTypes: Int = getActiveTetheringTypes(),
        rememberStopped: RoutingSession? = null,
    ): Int {
        // Include accepted starts Android has not published and use the last observed state if
        // Android cannot supply a fresh snapshot. Only confirmed local stops are restorable.
        val observedTypes = if (activeTypes >= 0) activeTypes else routingSession?.lastKnownTetheringTypes ?: 0
        val knownTypes = pendingTetheringTypes or observedTypes
        if (activeTypes < 0 && knownTypes == 0) return RESULT_INTERNAL_ERROR

        var result = RESULT_OK
        forEachTetheringType(knownTypes) { type, bit ->
            val stopResult = stopTetheringTypeLocked(type)
            if (stopResult == RESULT_OK && rememberStopped != null && activeTypes >= 0 && activeTypes and bit != 0) {
                rememberStopped.restoreAfterRebuild = rememberStopped.restoreAfterRebuild or bit
            } else if (stopResult != RESULT_OK && result == RESULT_OK) {
                result = stopResult
            }
        }
        // An individual type being absent does not prove that the global snapshot is complete
        // or that another downstream did not appear during the stop.
        return if (result == RESULT_OK && getActiveTetheringTypes() != 0) RESULT_INTERNAL_ERROR else result
    }

    /**
     * Queues a pause of the secondary engine while retaining the test TUN and downstreams.
     * Returning from this one-way call does not confirm completion. Once paused, clients remain
     * on a dead TUN until [synchronizeRouting] supplies the replacement configuration.
     */
    override fun notifyCoreStopping(token: String, launchId: String) = enqueueCoreUpdate {
        findRoutingSession(token)?.takeIf { it.appliedLaunchId == launchId }
            ?.let { pauseForCoreRestartLocked(it, "Main core stopping") }
    }

    private fun pauseForCoreRestartLocked(session: RoutingSession, reason: String) {
        if (routingIntent != RoutingIntent.MANAGED) return
        stopRoutingEngineLocked()
        val activeTypes = getActiveTetheringTypes()
        if (activeTypes >= 0) session.lastKnownTetheringTypes = activeTypes
        if (route is RouteHold.Local) {
            routingState = ROUTING_STATE_WAITING
            Log.i(
                TAG,
                "$reason; tethering core stopped while preserving the protected test network " +
                    "and tethering types " +
                    "0x${session.lastKnownTetheringTypes.toString(16)}",
            )
        } else {
            val tetheringResult = stopActiveTetheringLocked()
            setRoutingError("Protected test network is unavailable")
            Log.e(
                TAG,
                "$reason without a protected test network; disabled tethering " +
                    "with result $tetheringResult",
            )
        }
    }

    override fun synchronizeRouting(
        token: String,
        useHev: Boolean,
        profileName: String,
        dnsServers: Array<out String>,
        ipv6Enabled: Boolean,
        xudpKey: String,
        launchId: String,
        coreLease: ICoreTetheringLease,
        applyRequestId: String,
    ) = enqueueCoreUpdate {
        // The token identifies the user's enabled tethering session across core restarts;
        // launchId identifies one main-core configuration. Both must match: a live session alone
        // does not make a delayed configuration update current.
        val recovering = routingIntent == RoutingIntent.FRESH || routingIntent.retryingRecovery
        if (!recovering && routingIntent != RoutingIntent.MANAGED) return@enqueueCoreUpdate
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !coreLease.isCurrentLaunch(launchId)) return@enqueueCoreUpdate
        val parameters = HotspotRoutingParameters(launchId, useHev, profileName, dnsServers.toList(), ipv6Enabled, xudpKey)
        if (recovering) {
            startRoutingLocked(parameters, token, coreLease, recovering = true)
            acknowledgeAppliedLaunch(coreLease, launchId, applyRequestId)
            return@enqueueCoreUpdate
        }
        // A missing session in an existing service means the user stopped it, not service death.
        val session = findRoutingSession(token) ?: return@enqueueCoreUpdate
        val requireCurrent = { requireCurrentLaunch(coreLease, launchId) }
        runCatching {
            val needsApply = session.appliedLaunchId != launchId || !isRoutingReadyLocked()
            val launchConfig by lazy(LazyThreadSafetyMode.NONE) {
                HotspotRoutingLaunchConfig(parameters.copy(xudpKey = session.xudpKey), readEngineConfig(coreLease, launchId))
            }
            if (needsApply) {
                // Read and validate the configuration before changing the lease owner.
                val config = launchConfig
                watchCoreLifetimeLocked(coreLease)
                applyRoutingConfigLocked(config, session, requireCurrent)
                session.appliedLaunchId = launchId
            }
            if (needsApply || session.pendingRestoreTypes != 0) {
                restoreOrDeferLocked(session, requireCurrent) { launchConfig }?.let { failedTypes ->
                    finishRestoreLocked(session, failedTypes)
                    if (failedTypes == 0) Log.i(TAG, "Hotspot routing synchronized on ${testInterfaceName.orEmpty()}")
                }
            }
            acknowledgeAppliedLaunch(coreLease, launchId, applyRequestId)
        }.onFailure {
            // A newer launch/Stop will have its own queued event. Do not turn its stale predecessor
            // into an error or accidentally apply a configuration from the wrong launch.
            if (it is SupersededCoreLaunch) {
                // No engine from this update may remain live after its launch changes.
                if (session.appliedLaunchId == null || session.appliedLaunchId == launchId) {
                    pauseForCoreRestartLocked(session, "Main core launch changed")
                }
            } else if (it is RouteRenewalFailed) {
                failRouteCreationLocked(it, recovering = true)
            } else if (coreLease.isCurrentLaunch(launchId)) {
                failRoutingSynchronizationLocked(it)
            }
        }
    }

    private fun requireCurrentLaunch(lease: ICoreTetheringLease, launchId: String) {
        val current = try {
            lease.isCurrentLaunch(launchId)
        } catch (_: DeadObjectException) {
            false
        }
        if (!current) throw SupersededCoreLaunch()
    }

    private class SupersededCoreLaunch : IllegalStateException("Main core launch was superseded")

    // Unlike a downstream start failure, failed publication leaves no route to acknowledge.
    private class RouteRenewalFailed(cause: Throwable) : Exception(cause)

    private fun acknowledgeAppliedLaunch(lease: ICoreTetheringLease, launchId: String, applyRequestId: String) {
        val session = routingSession ?: return
        if (session.appliedLaunchId == launchId && isRoutingReadyLocked()) {
            runCatching { lease.confirmRoutingLaunch(session.token, launchId, applyRequestId) }
        }
    }

    override fun notifyCoreStartFailed(token: String, launchId: String, detail: String) = enqueueCoreUpdate {
        if (routingIntent != RoutingIntent.MANAGED) return@enqueueCoreUpdate
        if (findRoutingSession(token)?.appliedLaunchId != launchId) return@enqueueCoreUpdate
        failRoutingSynchronizationLocked(IllegalStateException(detail.ifBlank { "v2rayNG failed to restart" }))
    }

    private fun enqueueCoreUpdate(action: () -> Unit) {
        // The queue orders core events; the monitor also excludes synchronous UI commands.
        // Neither orders emergency stops, so start operations must check upstreamRejections too.
        coreUpdates.execute {
            synchronized(this) {
                runCatching(action).onFailure { Log.e(TAG, "Unable to apply core lifecycle update", it) }
                notifyStatusChanged()
            }
        }
    }

    private fun findRoutingSession(token: String): RoutingSession? {
        val session = routingSession
        if (session == null || token != session.token) {
            Log.w(TAG, "Ignoring hotspot update for an inactive or invalid session")
            return null
        }
        return session
    }

    /**
     * Keep the network request and TUN open in both failure domains. If the app dies, this
     * UserService retains them; if Shizuku dies, the main core retains the duplicates supplied
     * through [coreLease]. The lease Binder also reports a main-core death when no event can be sent.
     */
    private fun watchCoreLifetimeLocked(coreLease: ICoreTetheringLease) {
        val binder = coreLease.asBinder()
        check(!needsCleanupBeforeWatching(coreLease)) {
            "Cannot replace the owner of a remotely held route before cleanup"
        }
        if (coreLifetime?.binder === binder && binder.isBinderAlive) return
        val previousWatch = coreLifetime
        val recipient = IBinder.DeathRecipient {
            val session = routingSession
            val lacksLocalHold = route == null || route is RouteHold.CoreOnly
            if (coreLifetime?.binder === binder && lacksLocalHold && (session != null || route != null)) {
                // Taking the duplicate can itself fail. Dispatch the safety stop without
                // waiting behind an adoption/Stop already blocked on Android's confirmation.
                val activeTypes = observedTetheringTypes ?: 0
                requestEmergencyDownstreamStops(activeTypes or pendingTetheringTypes or (session?.lastKnownTetheringTypes ?: 0))
            }
            synchronized(this) {
                if (coreLifetime?.binder !== binder) return@synchronized
                coreLifetime = null
                routingSession?.let {
                    Log.w(TAG, "Main core process died without a stop notification")
                    if (routingIntent == RoutingIntent.MANAGED) {
                        pauseForCoreRestartLocked(it, "Main core process died")
                    } else if (lacksLocalHold) {
                        setRoutingError("Main core died without a retained protected network")
                    }
                    notifyStatusChanged()
                }
            }
        }
        val watch = LifetimeWatch(coreLease, binder, recipient)
        try {
            binder.linkToDeath(recipient, 0)
            shareTestNetworkWithCoreLocked(coreLease)
            check(binder.isBinderAlive) { "Replacement core died before its lease was installed" }
        } catch (error: Throwable) {
            watch.unlink()
            throw IllegalStateException("Main core is no longer running", error)
        }
        coreLifetime = watch
        previousWatch?.unlink()
        // A local TUN and its new duplicate are both live before releasing the old duplicate.
        if (route is RouteHold.Local && previousWatch?.binder !== binder) {
            route?.token?.let { token -> runCatching { previousWatch?.lease?.releaseTestNetwork(token) } }
        }
    }

    private fun needsCleanupBeforeWatching(lease: ICoreTetheringLease): Boolean {
        val retained = route as? RouteHold.CoreOnly ?: return false
        return retained.retainedOwner.asBinder() !== lease.asBinder()
    }

    private fun shareTestNetworkWithCoreLocked(lease: ICoreTetheringLease? = coreLifetime?.lease) {
        if (lease == null) return
        val local = route as? RouteHold.Local ?: return
        val handle = local.handle
        ParcelFileDescriptor.dup(handle.tun.fileDescriptor).use {
            lease.holdTestNetwork(TetheringNetworkLease(local.token, handle.interfaceName, it))
        }
    }

    private fun borrowRoute(lease: TetheringNetworkLease, owner: ICoreTetheringLease): RouteHold {
        // The previous publisher enabled this preference; preserve it until custody ends.
        ownsTestPreference = true
        return try {
            RouteHold.Borrowed(HeldTetheringNetwork(lease, connectivityManager), owner)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to retain a local hold on the previous test network", error)
            RouteHold.CoreOnly(lease.token, lease.interfaceName, owner)
        }
    }

    private fun clearCoreLifetimeWatchLocked() {
        // Detaching a death listener never releases a route. cleanupRouting owns that decision.
        val watch = coreLifetime
        coreLifetime = null
        watch?.unlink()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyRoutingConfigLocked(
        launchConfig: HotspotRoutingLaunchConfig,
        session: RoutingSession,
        requireCurrentLaunch: () -> Unit,
    ) {
        val parameters = launchConfig.parameters
        Log.i(TAG, "Synchronizing hotspot routing to profile ${parameters.profileName.ifBlank { "<unnamed>" }}")
        val currentlyActive = getActiveTetheringTypes()
        check(currentlyActive >= 0) { "Unable to read downstream state before synchronizing routing" }
        session.lastKnownTetheringTypes = currentlyActive

        requireCurrentLaunch()
        val localRoute = route as? RouteHold.Local
        val switchedInPlace = localRoute != null &&
            parameters.dnsServers == localRoute.dnsServers &&
            parameters.ipv6Enabled == localRoute.ipv6Enabled &&
            (routingActive || routingState == ROUTING_STATE_WAITING) &&
            runCatching {
                // Reusing the TUN avoids changing Android's selected tethering upstream during an
                // ordinary profile switch. Rebuild only if the engine cannot reuse its descriptor.
                Log.i(TAG, "Switching tethering to the new v2rayNG connection")
                stopRoutingEngineLocked()
                startRoutingEngineLocked(launchConfig, localRoute.handle.tun, requireCurrentLaunch)
            }.onFailure {
                if (it is SupersededCoreLaunch) throw it
                Log.w(TAG, "In-place hotspot engine switch failed; rebuilding the test network", it)
            }.isSuccess

        if (switchedInPlace) return

        // The in-place attempt may have taken time. Get a fresh snapshot before replacing the TUN.
        val activeTypes = getActiveTetheringTypes()
        check(activeTypes >= 0) { "Unable to read downstream state before rebuilding routing" }
        check(stopActiveTetheringLocked(activeTypes, rememberStopped = session) == RESULT_OK) {
            "Unable to pause tethering safely before rebuilding its protected route"
        }
        createRoutingLocked(launchConfig, requireCurrentLaunch)
    }

    /** Null means Android could not supply active downstreams; no restore was attempted. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun restoreTetheringTypesLocked(
        session: RoutingSession,
        requireCurrentLaunch: () -> Unit,
        config: () -> HotspotRoutingLaunchConfig,
    ): Int? {
        requireCurrentLaunch()
        val activeTypes = getActiveTetheringTypes()
        if (activeTypes < 0) return null
        val wifi = tetheringTypeBit(TETHERING_TYPE_WIFI)
        val types = activeTypes or session.pendingRestoreTypes
        session.lastKnownTetheringTypes = activeTypes

        var failedTypes = 0
        forEachTetheringType(types) { type, bit ->
            requireCurrentLaunch()
            val first = startTetheringTypeAttemptLocked(type, activeTypes and bit != 0)
            val result = retryWrongUpstream(first, soleTarget = types == bit) { renew ->
                Log.w(TAG, "Waiting before retrying protected tethering type $type")
                if (!sleepUnlessInterrupted(UPSTREAM_RETRY_DELAY_MILLIS)) return@retryWrongUpstream null
                requireCurrentLaunch()
                if (renew) {
                    // This downstream was confirmed stopped. Retain its restore intent if
                    // creating the replacement fails or a newer main launch takes over.
                    session.restoreAfterRebuild = session.restoreAfterRebuild or bit
                    renewIdleRouteLocked(session, config, requireCurrentLaunch)
                    requireCurrentLaunch()
                }
                startTetheringTypeAttemptLocked(type, alreadyEnabled = false)
            }
            // A failed start has its own cleanup/warning. Do not silently try it again later.
            session.restoreAfterRebuild = session.restoreAfterRebuild and bit.inv()
            if (result == RESULT_OK) {
                wrongUpstreamWarningTypes.getAndUpdate { it and bit.inv() }
                if (bit == wifi) session.pendingWifiStart = false
                session.lastKnownTetheringTypes = session.lastKnownTetheringTypes or bit
            } else {
                if (result == RESULT_UNPROTECTED_UPSTREAM) wrongUpstreamWarningTypes.getAndUpdate { it or bit }
                failedTypes = failedTypes or bit
                if (result == RESULT_STOP_UNCONFIRMED) restoreWarning = result
                if (bit == wifi && session.mode == TetheringMode.HOTSPOT) {
                    requireCurrentLaunch()
                    return failedTypes
                }
            }
        }
        return failedTypes
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun renewIdleRouteLocked(
        session: RoutingSession, config: () -> HotspotRoutingLaunchConfig, requireCurrentLaunch: () -> Unit,
    ) {
        fun downstreamsOff() = getActiveTetheringTypes() == 0 && pendingTetheringTypes == 0
        if (!downstreamsOff()) return
        val launchId = session.appliedLaunchId ?: throw SupersededCoreLaunch()
        val currentConfig = config()
        requireCurrentLaunch()
        // Both config and launch checks can cross Binder. Check downstreams last before releasing the TUN.
        if (!downstreamsOff()) return
        try {
            createRoutingLocked(currentConfig, requireCurrentLaunch)
        } catch (stale: SupersededCoreLaunch) {
            throw stale
        } catch (error: Throwable) {
            throw RouteRenewalFailed(error)
        }
        requireCurrentLaunch()
        session.appliedLaunchId = launchId
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun restoreOrDeferLocked(
        session: RoutingSession,
        requireCurrentLaunch: () -> Unit,
        config: () -> HotspotRoutingLaunchConfig,
    ): Int? {
        val restore = { restoreTetheringTypesLocked(session, requireCurrentLaunch, config) }
        val result = restore()
        if (result != null || session.pendingRestoreTypes == 0) {
            deferredRestore = null
            return result ?: 0
        }
        if (deferredRestore == null) {
            val retry = DeferredTetheringRestore()
            deferredRestore = retry
            scheduleRestoreRetryLocked(retry, session, requireCurrentLaunch, restore)
        }
        return null
    }

    private fun scheduleRestoreRetryLocked(
        retry: DeferredTetheringRestore,
        session: RoutingSession,
        requireCurrentLaunch: () -> Unit,
        restore: () -> Int?,
    ) {
        // Shut down or replace the engine and it clears this retry. The local token supersedes
        // queued work; requireCurrentLaunch still checks the independent main-core Binder.
        coreUpdates.schedule({
            synchronized(this) {
                if (deferredRestore !== retry) return@synchronized
                try {
                    val result = if (isRoutingReadyLocked()) restore()
                    else {
                        requireCurrentLaunch()
                        session.pendingRestoreTypes
                    }
                    val failedTypes = retry.finishOrRetry(result, session.pendingRestoreTypes)
                    if (failedTypes == null) {
                        scheduleRestoreRetryLocked(retry, session, requireCurrentLaunch, restore)
                        return@synchronized
                    }
                    deferredRestore = null
                    if (failedTypes != 0 && restoreWarning == RESULT_OK) restoreWarning = RESULT_ROUTING_FAILED
                    finishRestoreLocked(session, failedTypes)
                } catch (_: SupersededCoreLaunch) {
                    pauseForCoreRestartLocked(session, "Main core changed before deferred tethering restore")
                } catch (error: RouteRenewalFailed) {
                    failRouteCreationLocked(error, recovering = true)
                } catch (error: Throwable) {
                    deferredRestore = null
                    if (restoreWarning == RESULT_OK) restoreWarning = RESULT_ROUTING_FAILED
                    if (finishRestoreLocked(session, session.pendingRestoreTypes) == null) {
                        failRoutingSynchronizationLocked(error)
                    } else Log.e(TAG, "Unable to restore the initial hotspot", error)
                }
                notifyStatusChanged()
            }
        }, RESTORE_RETRY_DELAY_MILLIS, TimeUnit.MILLISECONDS)
    }

    private fun finishRestoreLocked(session: RoutingSession, failedTypes: Int, synchronous: Boolean = false): Int? {
        if (failedTypes != 0) Log.w(TAG, "Unable to restore tethering types 0x${failedTypes.toString(16)}")
        val wifiFailure = if (session.mode == TetheringMode.HOTSPOT) {
            initialHotspotFailure(failedTypes, restoreWarning, wrongUpstreamWarningTypes.get())
        } else null
        session.pendingWifiStart = false
        session.restoreAfterRebuild = 0
        if (wifiFailure == null) return null

        // Routing and Wi-Fi are one operation only in hotspot mode. The app persists a
        // deferred rollback by token so it cannot clear a newer session.
        val lease = coreLifetime?.lease
        val stopped = shutdownRoutingLocked() == RESULT_OK
        if (!synchronous) {
            restoreWarning = if (stopped) wifiFailure else RESULT_STOP_UNCONFIRMED
            runCatching { lease?.reportInitialHotspotRollback(session.token, stopped) }
                .onFailure { Log.w(TAG, "Unable to report the initial hotspot rollback", it) }
        }
        return if (stopped) wifiFailure else RESULT_STOP_PENDING
    }

    /** Visits exactly the tethering types represented in Android's non-negative bit mask. */
    private inline fun forEachTetheringType(types: Int, action: (type: Int, bit: Int) -> Unit) {
        var remaining = types
        while (remaining > 0) {
            val bit = Integer.lowestOneBit(remaining)
            action(Integer.numberOfTrailingZeros(bit), bit)
            remaining = remaining xor bit
        }
    }

    private fun failRoutingSynchronizationLocked(error: Throwable) {
        val detail = rootCauseMessage(error)
        Log.e(TAG, "Unable to synchronize hotspot routing: $detail", error)
        stopRoutingEngineLocked()
        if (route is RouteHold.Local) {
            routingState = ROUTING_STATE_WAITING
            Log.w(TAG, "Tethering remains fail-closed on ${testInterfaceName.orEmpty()}")
        } else {
            val tetheringResult = stopActiveTetheringLocked()
            if (tetheringResult == RESULT_OK) cleanupRouting()
            setRoutingError(detail)
        }
    }

    override fun destroy() {
        if (synchronized(this) { shutdownRoutingLocked(exitAfterStop = true) } != RESULT_OK) {
            Log.e(TAG, "Refusing to destroy the UserService while tethering may still be active")
        }
    }

    private fun finishDestroy() {
        // Exit off the stop caller's Binder thread. A reply lost during process exit is
        // reconciled against the replacement service, not treated as a failed cleanup.
        runCatching { coreUpdates.execute(::exitUserService) }
    }

    private fun exitUserService() {
        if (upstreamMonitorOwner.isInitialized()) upstreamMonitor.close()
        emergencyStops.close()
        coreUpdates.shutdownNow()
        System.exit(0)
    }

    /**
     * Changes one real Android tethering downstream while preserving the protected-upstream
     * invariant.
     *
     * `setPreferTestNetworks(true)` influences Android's upstream choice, but it does not make the
     * subsequent tethering start atomic. The callback can also arrive before the downstream and
     * its selected upstream are visible. A successful start is consequently not returned to the
     * app until the downstream is active and its actual upstream is exactly [testInterfaceName].
     */
    private fun startTetheringTypeAttemptLocked(type: Int, alreadyEnabled: Boolean): Int {
        val rejection = upstreamRejections.get()
        val bit = tetheringTypeBit(type)
        val expectedUpstream = (route as? RouteHold.Local)?.interfaceName
        if (!isRoutingReadyLocked() || expectedUpstream.isNullOrBlank()) {
            Log.e(TAG, "Refusing to start tethering before protected routing is ready")
            return RESULT_ROUTING_FAILED
        }

        val stopState = emergencyStops.state(type)
        if (stopState == TetheringEmergencyStops.State.WAITING_FOR_REPLY) return RESULT_STOP_UNCONFIRMED
        val wasStopping = stopState != null || stoppingTetheringTypes and bit != 0
        if (wasStopping && stopTetheringTypeLocked(type) != RESULT_OK) {
            return RESULT_STOP_UNCONFIRMED
        }
        val preferenceReady = runCatching { setPreferTestNetworks(true) }
            .onFailure { Log.e(TAG, "Unable to select the protected tethering upstream", it) }
            .isSuccess
        if (!preferenceReady) return stopAfterFailedStartLocked(type, RESULT_INTERNAL_ERROR)

        var needsStart = !alreadyEnabled || wasStopping
        if (!needsStart && !awaitUpstream().matches(expectedUpstream)) {
            // A downstream started outside this protected session may remain latched to its old
            // physical upstream. Restart it so Android applies the test-network preference while
            // making the new upstream selection.
            Log.w(TAG, "Resetting tethering type $type before protected startup")
            val stopResult = stopTetheringTypeLocked(type)
            if (stopResult != RESULT_OK) return stopAfterFailedStartLocked(type, stopResult)
            needsStart = true
        }

        if (needsStart) {
            // A reset clears its previous in-flight marker. Record every actual platform
            // start again before crossing Binder, including starts after a successful reset.
            val admitted = emergencyStops.admitStart(type) { startingTetheringTypes = startingTetheringTypes or bit }
            if (!admitted) return RESULT_STOP_UNCONFIRMED
            val startResult = changeTetheringEnabled(type, true)
            if (startResult != RESULT_OK) {
                if (startResult != RESULT_INTERNAL_ERROR) startingTetheringTypes = startingTetheringTypes and bit.inv()
                return stopAfterFailedStartLocked(type, startResult)
            }
            if (!awaitTetheringTypeState(type, enabled = true)) {
                return stopAfterFailedStartLocked(type, RESULT_INTERNAL_ERROR)
            }
        }

        val upstream = awaitUpstream()
        val result = upstream.startResult(expectedUpstream, rejection != upstreamRejections.get())
        if (result != RESULT_OK) {
            // Do not wait for a non-empty physical upstream to hand over later: once Android has
            // installed that forwarding path, tethered traffic may already bypass v2rayNG.
            val actualUpstream = when (upstream) {
                is TetheringUpstream.Resolved -> upstream.interfaceName
                TetheringUpstream.Unverified -> "<unverified>"
                TetheringUpstream.Awaiting -> "<none>"
            }
            Log.e(TAG, "Refusing tethering type $type: upstream protection failed (last observed: $actualUpstream)")
            return stopAfterFailedStartLocked(type, result)
        }

        startingTetheringTypes = startingTetheringTypes and bit.inv()
        return RESULT_OK
    }

    private fun sleepUnlessInterrupted(millis: Long): Boolean = try {
        Thread.sleep(millis)
        true
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun createUpstreamMonitor(onChanged: () -> Unit = ::onTetheringChanged): TetheringUpstreamMonitor {
        return if (usesPublicTetheringApi()) {
            TetheringApi36.observeUpstream(
                tetheringManager,
                connectivityManager,
                executor,
                onChanged,
            )
        } else {
            TetheringPlatformCompat.observeUpstreamLegacy(
                tetheringManager,
                connectivityManager,
                executor,
                onChanged,
            )
        }
    }

    private fun onTetheringChanged() {
        emergencyStops.confirmObservedStops()
        stopUnprotectedDownstreams()
        notifyStatusChanged()
    }

    /**
     * Safety must not queue behind the lifecycle monitor: native startup and the bounded retry
     * can take seconds while another downstream is already carrying traffic. Read the callback's
     * snapshot and dispatch all stops without waiting for any individual acknowledgement.
     * Normal lifecycle operations still verify Android's final stopped state before releasing a
     * TUN. The rejection counter also prevents an overlapping start from reporting success.
     */
    private fun stopUnprotectedDownstreams() {
        val expected = testInterfaceName ?: return
        val actual = when (val upstream = upstreamMonitor.upstream) {
            is TetheringUpstream.Resolved -> {
                if (upstream.matches(expected)) return
                upstream.interfaceName
            }
            TetheringUpstream.Unverified -> "<unverified>"
            TetheringUpstream.Awaiting -> return
        }

        val activeTypes = observedTetheringTypes ?: routingSession?.lastKnownTetheringTypes ?: 0
        val affectedTypes = activeTypes or pendingTetheringTypes
        if (affectedTypes == 0) return

        upstreamRejections.incrementAndGet()
        wrongUpstreamWarningTypes.getAndUpdate { it or affectedTypes }
        Log.e(TAG, "Android moved tethering to unprotected upstream $actual; stopping downstreams")
        requestEmergencyDownstreamStops(affectedTypes)
    }

    private fun requestEmergencyDownstreamStops(affectedTypes: Int) {
        forEachTetheringType(affectedTypes) { type, _ -> emergencyStops.request(type) }
    }

    private fun requestEmergencyStop(type: Int, onResult: (Boolean) -> Unit) {
        runCatching {
            if (usesPublicTetheringApi()) {
                TetheringApi36.requestStopTethering(tetheringManager, type, executor) { result ->
                    onResult(result == RESULT_OK)
                }
            } else {
                onResult(TetheringPlatformCompat.stopTethering(tetheringManager, type) == RESULT_OK)
            }
        }.onFailure {
            Log.e(TAG, "Unable to request emergency stop for tethering type $type", it)
            onResult(false)
        }
    }

    private fun notifyStatusChanged() {
        val listener = statusListener.get() ?: return
        runCatching { listener.onStatusChanged() }
            .onFailure { statusListener.compareAndSet(listener, null) }
    }

    private fun isRoutingReadyLocked(): Boolean {
        return when (routingState) {
            ROUTING_STATE_ACTIVE_NATIVE -> nativeController?.isRunning == true
            // Stock HEV exposes worker liveness, not completion of native initialization.
            ROUTING_STATE_ACTIVE_HEV -> TProxyService.isExternalTunnelRunning()
            else -> false
        }
    }

    private fun stopAfterFailedStartLocked(type: Int, startResult: Int): Int {
        // Cleanup is part of the safety contract. Prefer its failure when Android could not be
        // observed stopping, because the original start error no longer describes the main risk.
        val stopResult = stopTetheringTypeLocked(type)
        return if (stopResult == RESULT_OK) startResult else stopResult
    }

    private fun stopTetheringTypeLocked(type: Int): Int {
        val bit = tetheringTypeBit(type)
        stoppingTetheringTypes = stoppingTetheringTypes or bit
        val startMayStillBePending = startingTetheringTypes and bit != 0
        val neverObservedOn = startMayStillBePending && observedTetheringTypes?.and(bit) != bit
        val stopResult = changeTetheringEnabled(type, false)
        if ((!startMayStillBePending || stopResult == RESULT_OK || emergencyStops.wasAccepted(type)) &&
            (!neverObservedOn || confirmFreshStop(type)) && awaitTetheringTypeState(type, enabled = false)
        ) {
            startingTetheringTypes = startingTetheringTypes and bit.inv()
            stoppingTetheringTypes = stoppingTetheringTypes and bit.inv()
            emergencyStops.confirm(type)
            return RESULT_OK
        }
        Log.e(TAG, "Could not confirm tethering type $type stopped")
        return if (stopResult == RESULT_OK) RESULT_INTERNAL_ERROR else stopResult
    }

    // If Start timed out, the cached empty list can predate both requests. Only this
    // ambiguous path needs an independent snapshot registered after Stop.
    private fun confirmFreshStop(type: Int): Boolean = runCatching {
        createUpstreamMonitor {}.use { monitor ->
            monitor.awaitInterfaces(CALLBACK_TIMEOUT_SECONDS).none { it.type == type }
        }
    }.onFailure { Log.w(TAG, "Unable to verify shutdown after a pending Start", it) }.getOrDefault(false)

    private fun awaitTetheringTypeState(type: Int, enabled: Boolean): Boolean {
        val bit = tetheringTypeBit(type)
        return awaitResult(TETHERING_STATE_TIMEOUT_SECONDS) {
            val activeTypes = getActiveTetheringTypes()
            if (activeTypes >= 0 && (activeTypes and bit != 0) == enabled) true else null
        } == true
    }

    private fun awaitUpstream(): TetheringUpstream = awaitResult(UPSTREAM_SELECTION_TIMEOUT_SECONDS) {
        upstreamMonitor.upstream.takeUnless { it == TetheringUpstream.Awaiting }
    } ?: TetheringUpstream.Awaiting

    /** Keep the observation that completed the wait; null means timeout or interruption. */
    private inline fun <T : Any> awaitResult(timeoutSeconds: Long, poll: () -> T?): T? {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (true) {
            poll()?.let { return it }
            if (System.nanoTime() >= deadline) return null
            if (!sleepUnlessInterrupted(TETHERING_STATE_POLL_MILLIS)) return null
        }
    }

    private fun changeTetheringEnabled(type: Int, enabled: Boolean): Int {
        return runCatching {
            when {
                enabled && usesPublicTetheringApi() -> TetheringApi36.startTethering(
                    tetheringManager,
                    type,
                    executor,
                    CALLBACK_TIMEOUT_SECONDS,
                )
                enabled -> TetheringPlatformCompat.startTethering(
                    tetheringManager,
                    type,
                    executor,
                    CALLBACK_TIMEOUT_SECONDS,
                )
                usesPublicTetheringApi() ->
                    TetheringApi36.stopTethering(
                        tetheringManager,
                        type,
                        executor,
                        CALLBACK_TIMEOUT_SECONDS,
                    )
                else -> TetheringPlatformCompat.stopTethering(
                    tetheringManager,
                    type,
                )
            }
        }.onFailure {
            Log.e(TAG, "Unable to set tethering type $type enabled=$enabled", it)
        }.getOrDefault(RESULT_INTERNAL_ERROR)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun createTestNetwork(dnsServers: List<String>, ipv6Enabled: Boolean): TestNetworkHandle {
        val manager = checkNotNull(shellContext.getSystemService(TEST_NETWORK_SERVICE)) {
            "TestNetworkManager is unavailable on this Android build"
        }
        // TestNetworkManager installs a default route for every represented address family.
        // Tethering can then delegate this synthetic /64 while Xray owns the shared TUN fd.
        val addresses = buildList {
            add(createLinkAddress(AppConfig.SHIZUKU_TUN_ADDR_V4))
            if (ipv6Enabled) add(createLinkAddress(AppConfig.SHIZUKU_TUN_ADDR_V6))
        }
        val handle = createTestNetworkHandle(manager, addresses)
        route = RouteHold.Local(checkNotNull(routingSession).token, handle, dnsServers, ipv6Enabled)

        // Register the duplicate request and TUN descriptor before publishing the network. From
        // this point on, either the core process or this UserService can preserve the fail-closed
        // upstream if the other process disappears.
        shareTestNetworkWithCoreLocked()
        connectivityManager.requestNetwork(TetheringPlatformCompat.testNetworkRequest(), handle.callback)

        val properties = LinkProperties().apply {
            interfaceName = handle.interfaceName
            setLinkAddresses(addresses)
            // Mirror CoreVpnService instead of inventing tethering-specific resolvers. The core
            // configuration decides whether port 53 is handled by v2rayNG's local DNS outbound.
            val configuredDns = dnsServers.map(InetAddress::getByName)
            setDnsServers(buildList {
                addAll(configuredDns)
                // Android requires an IPv6 DNS server before it will advertise an upstream /64.
                // Most existing VPN DNS settings are IPv4-only, so append an internal ULA hint;
                // it is not a hardcoded external resolver and configured servers remain first.
                if (ipv6Enabled && configuredDns.none { it is Inet6Address }) {
                    add(InetAddress.getByName(AppConfig.SHIZUKU_TUN_DNS_HINT_V6))
                }
            })
        }
        val setupMethod = manager.javaClass.getMethod(
            "setupTestNetwork",
            LinkProperties::class.java,
            java.lang.Boolean.TYPE,
            IBinder::class.java,
        )
        setupMethod.invoke(manager, properties, true, handle.networkLifetimeToken)

        check(handle.awaitPublished()) { "Android did not publish the test-network TUN" }
        return handle
    }

    /**
     * TestNetworkManager is a module-library API, not an app API. Remove this reflection only when
     * the public SDK exposes create/setup/teardown test-network calls with equivalent lifetime-token
     * semantics and the feature no longer supports an older API without that public replacement.
     */
    private fun createTestNetworkHandle(
        manager: Any,
        addresses: List<LinkAddress>,
    ): TestNetworkHandle {
        val addressArray = addresses.toTypedArray()
        val testInterface = manager.javaClass
            .getMethod("createTunInterface", addressArray.javaClass)
            .invoke(manager, addressArray as Any)
            ?: error("TestNetworkManager returned no TUN interface")
        val tun = testInterface.javaClass.getMethod("getFileDescriptor")
            .invoke(testInterface) as ParcelFileDescriptor
        return try {
            val interfaceName = testInterface.javaClass.getMethod("getInterfaceName")
                .invoke(testInterface) as String
            TestNetworkHandle(
                manager = manager,
                tun = tun,
                interfaceName = interfaceName,
                connectivityManager = connectivityManager,
                // The service and normal app are independent failure domains. Let system_server
                // anchor the published test network so either process can disappear without
                // Android immediately moving active tethering to a physical upstream.
                networkLifetimeToken = checkNotNull(SystemServiceHelper.getSystemService(Context.CONNECTIVITY_SERVICE)) {
                    "Android connectivity service has no Binder"
                },
            )
        } catch (error: Throwable) {
            runCatching { tun.close() }
            throw error
        }
    }

    private fun setPreferTestNetworks(prefer: Boolean) {
        // This hidden API is the only way to make tethering consider TRANSPORT_TEST upstreams.
        // Remove it only when a public API provides the same opt-in on every supported feature API,
        // or when the design stops using a test network as the protected upstream.
        tetheringManager.javaClass
            .getMethod("setPreferTestNetworks", java.lang.Boolean.TYPE)
            .invoke(tetheringManager, prefer)
        ownsTestPreference = prefer
    }

    private fun startRoutingEngineLocked(
        config: HotspotRoutingLaunchConfig,
        tun: ParcelFileDescriptor,
        requireCurrentLaunch: () -> Unit,
    ) {
        requireCurrentLaunch()
        val fd = tun.fd
        if (config.parameters.useHev) {
            startHev(config.engineContent, fd)
        } else {
            val lease = checkNotNull(coreLifetime?.lease) { "Core asset lease is unavailable" }
            startNativeXray(config.engineContent, fd, stageNativeAssets(lease), config.parameters.xudpKey)
        }
        setRoutingActiveLocked(config.parameters)
    }

    /**
     * The ordinary app now keeps geodata and user assets in app-private storage, which the shell
     * UserService cannot traverse. Stream those files through the existing private core lease and
     * cache them in the shell runtime directory. The fingerprint avoids recopying unchanged files
     * during ordinary profile and network synchronization.
     */
    private fun stageNativeAssets(coreLease: ICoreTetheringLease): String {
        val directory = File(SHELL_RUNTIME_DIR, ASSET_DIRECTORY_NAME).apply { mkdirs() }
        check(OsConstants.S_ISDIR(Os.lstat(directory.path).st_mode)) { "Invalid tethering asset directory" }
        Os.chmod(directory.path, OsConstants.S_IRWXU)
        val inventory = coreLease.assetInventory()
        val names = inventory.keySet()
        require(names.all { it.isNotBlank() && File(it).name == it }) { "Invalid core asset name" }
        val assets = names.associateWith { inventory.getString(it) }
        if (assets == stagedAssets && names.all { File(directory, it).isFile }) {
            return directory.absolutePath
        }

        stagedAssets = null
        directory.listFiles()?.filter { it.isFile && it.name !in names }?.forEach { it.delete() }
        names.forEach { name ->
            val target = File(directory, name)
            val temporary = File.createTempFile("asset-", null, directory)
            runCatching {
                Os.chmod(temporary.path, OsConstants.S_IRUSR or OsConstants.S_IWUSR)
                ParcelFileDescriptor.AutoCloseInputStream(coreLease.openAssetFile(name)).use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                check(temporary.renameTo(target)) { "Unable to install tethering asset $name" }
            }.onFailure {
                temporary.delete()
                throw it
            }
        }
        stagedAssets = assets
        return directory.absolutePath
    }

    private fun readEngineConfig(coreLease: ICoreTetheringLease, launchId: String): String {
        val descriptor = coreLease.openEngineConfig(launchId)
        val config = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        require(config.isNotBlank()) { "Tethering engine configuration is empty" }
        // Reading can block across Binder while the main core switches to a newer launch.
        requireCurrentLaunch(coreLease, launchId)
        return config
    }

    private fun setRoutingActiveLocked(config: HotspotRoutingParameters) {
        routingProfileName = config.profileName
        routingState = if (config.useHev) ROUTING_STATE_ACTIVE_HEV else ROUTING_STATE_ACTIVE_NATIVE
        // A live daemon Binder does not imply a live VPN. If the Stop broadcast was lost,
        // use the existing worker health check to retire an obsolete launch as well.
        engineHealthCheck = coreUpdates.scheduleWithFixedDelay({
            synchronized(this) {
                val previous = routingState
                val session = routingSession
                val id = session?.appliedLaunchId
                if (id != null && !runCatching { coreLifetime?.lease?.isCurrentLaunch(id) == true }.getOrDefault(false)) {
                    pauseForCoreRestartLocked(session, "Main core launch no longer current")
                }
                if (currentRoutingStateLocked() != previous) notifyStatusChanged()
                if (routingState == ROUTING_STATE_ERROR) engineHealthCheck?.cancel(false)
            }
        }, 2, 2, TimeUnit.SECONDS)
    }

    private fun setRoutingError(detail: String) {
        routingState = ROUTING_STATE_ERROR
        Log.e(TAG, detail)
    }

    private fun stopRoutingEngineLocked() {
        deferredRestore = null
        routingSession?.appliedLaunchId = null
        engineHealthCheck?.cancel(false)
        engineHealthCheck = null
        runCatching { nativeController?.stopLoop() }
            .onFailure { Log.w(TAG, "Unable to stop native hotspot core", it) }
        nativeController = null
        runCatching { if (hevConfigFile != null) TProxyService.stopExternalTunnel() }
            .onFailure { Log.w(TAG, "Unable to stop hotspot HEV", it) }
        hevConfigFile?.let { runCatching { it.close() } }
        hevConfigFile = null
    }

    private fun startHev(config: String, fd: Int) {
        // Stock HEV opens the path on its worker thread. Unlink before writing credentials,
        // then keep the descriptor alive until the worker stops, even if startup is delayed.
        val file = File.createTempFile("v2rayng-hotspot-", null, File(SHELL_RUNTIME_DIR))
        val descriptor = RandomAccessFile(file, "rw").use {
            check(file.delete()) { "Unable to unlink the HEV configuration" }
            it.write(config.toByteArray())
            ParcelFileDescriptor.dup(it.fd)
        }
        hevConfigFile = descriptor
        check(TProxyService.startExternalTunnel("/proc/self/fd/${descriptor.fd}", fd)) { "Unable to start HEV tethering engine" }
    }

    private fun startNativeXray(
        config: String,
        fd: Int,
        assetPath: String,
        xudpKey: String,
    ) {
        Seq.setContext(appContext)
        Libv2ray.initCoreEnv(assetPath, xudpKey)
        val controller = Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun startup(): Long = 0
            override fun shutdown(): Long = 0
            override fun onEmitStatus(code: Long, status: String?): Long {
                Log.i(TAG, "Hotspot Xray status $code: ${status.orEmpty()}")
                return 0
            }
        })
        try {
            controller.startLoop(config, fd)
            check(controller.isRunning) { "Native Xray hotspot core did not start" }
            nativeController = controller
        } catch (error: Throwable) {
            runCatching { controller.stopLoop() }
            throw error
        }
    }

    private fun cleanupRouting() {
        // Callers stop real tethering first. Releasing the engine and TUN in this order then leaves
        // no downstream that Android could silently move back to a physical upstream.
        stopRoutingEngineLocked()
        val held = route
        route = null
        if (held != null) runCatching { (held.retainedOwner ?: coreLifetime?.lease)?.releaseTestNetwork(held.token) }
        held?.release()
        routingProfileName = ""

        if (ownsTestPreference) {
            runCatching { setPreferTestNetworks(false) }
                .onFailure { Log.w(TAG, "Unable to restore tethering upstream preference", it) }
        }
    }

    private fun createLinkAddress(cidr: String): LinkAddress {
        // LinkAddress has no public app-SDK constructor through API 37. Replace this reflection only
        // after the public SDK gains a CIDR-equivalent factory on every supported feature API.
        return LinkAddress::class.java.getDeclaredConstructor(String::class.java).run {
            isAccessible = true
            newInstance(cidr)
        }
    }

    private fun rootCauseMessage(error: Throwable): String {
        var current = error
        while (current.cause != null && current.cause !== current) current = current.cause!!
        return current.message?.takeIf { it.isNotBlank() } ?: current.javaClass.simpleName
    }

    companion object {
        private const val TAG = "ShizukuTethering"
        // Bump for service or AIDL changes even when a developer replaces code in place.
        private const val USER_SERVICE_VERSION = 20_260_783
        private const val TETHERING_SERVICE = "tethering"
        private const val TEST_NETWORK_SERVICE = "test_network"
        private val TETHERING_IPV6_PREFIX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AppConfig.SHIZUKU_TUN_ADDR_V6.let { cidr ->
                IpPrefix(
                    InetAddress.getByName(cidr.substringBefore('/')),
                    cidr.substringAfter('/').toInt(),
                )
            }
        } else null
        private const val SHELL_RUNTIME_DIR = "/data/local/tmp"
        private const val ASSET_DIRECTORY_NAME = "v2rayng-tethering-assets"
        private const val CALLBACK_TIMEOUT_SECONDS = 10L
        private const val TEST_NETWORK_TIMEOUT_SECONDS = 15L
        private const val TETHERING_STATE_TIMEOUT_SECONDS = 10L
        private const val UPSTREAM_SELECTION_TIMEOUT_SECONDS = 5L
        // Debounce rapid starts; safety depends on confirmed shutdown and publication, not this delay.
        private const val UPSTREAM_RETRY_DELAY_MILLIS = 500L
        private const val TETHERING_STATE_POLL_MILLIS = 200L
        private const val RESTORE_RETRY_DELAY_MILLIS = 500L

        const val TETHERING_TYPE_WIFI = 0
        const val TETHERING_TYPE_USB = 1
        const val TETHERING_TYPES_UNKNOWN = -1

        // Keep the existing Binder status values; 1 and 4 were transient start/stop statuses.
        const val ROUTING_STATE_DISABLED = 0
        const val ROUTING_STATE_ACTIVE_HEV = 2
        const val ROUTING_STATE_ACTIVE_NATIVE = 3
        const val ROUTING_STATE_ERROR = 5
        const val ROUTING_STATE_WAITING = 6

        const val RESULT_OK = 0
        const val RESULT_INTERNAL_ERROR = -1
        const val RESULT_ROUTING_FAILED = -2
        const val RESULT_INVALID_SESSION = -4
        const val RESULT_ALREADY_ACTIVE = -5
        const val RESULT_UNPROTECTED_UPSTREAM = -6
        const val RESULT_WAITING_FOR_CORE = -7
        const val RESULT_STOP_PENDING = -8
        const val RESULT_STOP_UNCONFIRMED = -9
        const val RESULT_UNSAFE_DOWNSTREAM = -10
        const val RECONCILE_PENDING = 0
        const val RECONCILE_ENABLED = 1
        const val RECONCILE_CLEARED = 2

        internal fun createUserServiceArgs() = Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShizukuTetheringService::class.java.name)
        )
            .daemon(true)
            .processNameSuffix("shizuku_tethering")
            .debuggable(BuildConfig.DEBUG)
            // Recreate the shell process when Android replaces the APK and its native-library
            // directory, even on an update with the same Android versionCode.
            .version((AngApplication.application.applicationInfo.sourceDir.hashCode() xor USER_SERVICE_VERSION) and Int.MAX_VALUE)
    }
}

private const val MAX_WRONG_UPSTREAM_RETRIES = 5

internal inline fun retryWrongUpstream(firstResult: Int, soleTarget: Boolean, retry: (renewIfIdle: Boolean) -> Int?): Int {
    var result = firstResult
    for (attempt in 1..MAX_WRONG_UPSTREAM_RETRIES) {
        if (result != ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM) return result
        result = retry(soleTarget && attempt % 2 == 0) ?: return result
    }
    return result
}

internal fun initialHotspotFailure(failedTypes: Int, warning: Int, wrongUpstreamTypes: Int): Int? {
    val wifiBit = tetheringTypeBit(ShizukuTetheringService.TETHERING_TYPE_WIFI)
    return when {
        failedTypes and wifiBit == 0 -> null
        warning == ShizukuTetheringService.RESULT_STOP_UNCONFIRMED -> warning
        wrongUpstreamTypes and wifiBit != 0 -> ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM
        else -> ShizukuTetheringService.RESULT_ROUTING_FAILED
    }
}

/** A short, launch-scoped retry budget for a downstream snapshot Android cannot yet supply. */
internal class DeferredTetheringRestore(private var attemptsLeft: Int = 4) {
    fun finishOrRetry(failedTypes: Int?, pendingTypes: Int): Int? =
        failedTypes ?: pendingTypes.takeIf { --attemptsLeft <= 0 }
}

/** Tracks outstanding emergency stops independently of the routing lifecycle monitor. */
internal class TetheringEmergencyStops(
    private val requestStop: (Int, (Boolean) -> Unit) -> Unit,
    private val isStopped: (Int) -> Boolean,
    private val onUnconfirmed: (Int) -> Unit,
    private val stillUnsafe: () -> Boolean = { true },
    private val schedule: ((() -> Unit) -> Unit)? = null,
) : AutoCloseable {
    // WAITING_FOR_REPLY requires both a verified Off and at least one outstanding reply.
    enum class State { VERIFYING, WAITING_FOR_REPLY, SLOW_RETRY }

    private class Attempt {
        var accepted = false
        var submitted = 0
        var state = State.VERIFYING
    }

    private val lock = Any()
    private val attempts = mutableMapOf<Int, Attempt>()
    private val worker = Executors.newSingleThreadScheduledExecutor()

    fun request(type: Int) = synchronized(lock) {
        if (worker.isShutdown || type in attempts) return@synchronized
        val attempt = Attempt()
        attempts[type] = attempt
        sendLocked(type, attempt)
        verifyLater(type, attempt, MAX_STOP_CHECKS)
    }

    fun state(type: Int) = synchronized(lock) { attempts[type]?.state }
    fun hasUnconfirmedStop() = synchronized(lock) { attempts.keys.any { !isStopped(it) } && stillUnsafe() }
    fun wasAccepted(type: Int) = synchronized(lock) { attempts[type]?.accepted == true }

    // Reserve Start under the same short lock used to submit emergency Stops. Never wait for
    // Android or take the routing lifecycle lock here.
    fun admitStart(type: Int, reserve: () -> Unit): Boolean = synchronized(lock) {
        if (type in attempts) return@synchronized false
        reserve()
        true
    }

    fun confirm(type: Int) = synchronized(lock) {
        attempts[type]?.let { confirmLocked(type, it) }
    }

    fun confirmObservedStops() = synchronized(lock) {
        attempts.toList().forEach { (type, attempt) ->
            if (isStopped(type)) confirmLocked(type, attempt)
            else if (attempt.state == State.WAITING_FOR_REPLY) attempt.state = State.VERIFYING
        }
    }

    private fun confirmLocked(type: Int, attempt: Attempt) {
        // API 36+ submits Stop asynchronously. Give replies the bounded verification window
        // to arrive, but a lost reply must not veto Start forever after Android confirms Off.
        if (attempt.submitted == 0 || attempt.state == State.SLOW_RETRY) attempts.remove(type)
        else attempt.state = State.WAITING_FOR_REPLY
    }

    private fun sendLocked(type: Int, attempt: Attempt) {
        attempt.submitted++
        requestStop(type) { accepted ->
            synchronized(lock) {
                if (attempts[type] === attempt) {
                    attempt.submitted--
                    attempt.accepted = attempt.accepted || accepted
                    if (attempt.state == State.WAITING_FOR_REPLY) {
                        if (isStopped(type)) confirmLocked(type, attempt)
                        else attempt.state = State.VERIFYING
                    }
                }
            }
        }
    }

    private fun verifyLater(type: Int, attempt: Attempt, checksLeft: Int) {
        val verify = {
            synchronized(lock) {
                if (attempts[type] === attempt) {
                    when {
                        isStopped(type) -> {
                            if (checksLeft <= 1) attempts.remove(type) else confirmLocked(type, attempt)
                        }
                        checksLeft == 1 -> {
                            attempt.state = State.SLOW_RETRY
                            onUnconfirmed(type)
                        }
                        // A rejected Stop may produce no further Android callbacks. Keep
                        // checking at a low rate, but do not stop a recovered route.
                        checksLeft == 0 -> if (stillUnsafe()) sendLocked(type, attempt)
                        else -> {
                            attempt.state = State.VERIFYING
                            sendLocked(type, attempt)
                        }
                    }
                    if (attempts[type] === attempt) {
                        verifyLater(type, attempt, (checksLeft - 1).coerceAtLeast(0))
                    }
                }
            }
            Unit
        }
        if (schedule != null) schedule.invoke(verify)
        else runCatching {
            val delay = if (checksLeft == 0) SLOW_RETRY_MILLIS else STOP_CHECK_MILLIS
            worker.schedule(verify, delay, TimeUnit.MILLISECONDS)
        }
    }

    override fun close() = synchronized(lock) {
        worker.shutdownNow()
        attempts.clear()
    }

    private companion object {
        const val MAX_STOP_CHECKS = 3
        const val STOP_CHECK_MILLIS = 500L
        const val SLOW_RETRY_MILLIS = 5_000L
    }
}
