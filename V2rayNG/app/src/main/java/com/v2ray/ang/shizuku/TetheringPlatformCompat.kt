package com.v2ray.ang.shizuku

import android.annotation.SuppressLint
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** TetheringManager compatibility for Android 13 through 15. */
internal object TetheringPlatformCompat {

    // Remove WrongConstant only when TRANSPORT_TEST enters the public SDK, or when the protected
    // upstream stops being an Android test network and this request is deleted with it.
    @SuppressLint("WrongConstant")
    fun testNetworkRequest(): NetworkRequest = NetworkRequest.Builder()
        .addTransportType(TRANSPORT_TEST)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
        .build()

    fun observeUpstreamLegacy(
        service: Any,
        connectivityManager: ConnectivityManager,
        executor: Executor,
        onChanged: () -> Unit,
    ): TetheringUpstreamMonitor {
        require(Build.VERSION.SDK_INT in Build.VERSION_CODES.TIRAMISU until Build.VERSION_CODES.BAKLAVA)
        // API 33-35 hide this callback and the downstream-state APIs used below. Delete this
        // reflection branch only when the feature's minimum supported API becomes 36; API 36 made
        // the required TetheringManager types public, but that does not help older installations.
        val callbackClass = Class.forName(TETHERING_EVENT_CALLBACK_CLASS)
        check(callbackClass.isInterface) { "Tethering event callback is not an interface" }
        val interfaceClass = Class.forName("android.net.TetheringInterface")
        val getType = interfaceClass.getMethod("getType")
        val getInterface = interfaceClass.getMethod("getInterface")
        val register = service.javaClass.getMethod("registerTetheringEventCallback", Executor::class.java, callbackClass)
        val unregister = service.javaClass.getMethod("unregisterTetheringEventCallback", callbackClass)
        val monitor = TetheringUpstreamMonitor(connectivityManager, onChanged)
        val callback = Proxy.newProxyInstance(
            TetheringPlatformCompat::class.java.classLoader,
            arrayOf(callbackClass),
        ) { proxy, method, arguments ->
            when (method.name) {
                "onUpstreamChanged" -> {
                    val network = arguments?.firstOrNull() as? Network
                    monitor.onUpstreamChanged(network)
                    null
                }
                "onTetheredInterfacesChanged" -> {
                    // API 33 already supplies Set<TetheringInterface>; only its SDK visibility
                    // changes in API 36. Read that event, not getTetheredIfaces(): the manager's
                    // separate internal callback may not have updated its cache yet.
                    monitor.onInterfacesChanged(runCatching {
                        val downstreams = arguments?.firstOrNull() as? Set<*>
                            ?: error("Tethering callback did not supply interface identities")
                        downstreams.map { downstream ->
                            ActiveTetheringInterface(getType.invoke(downstream) as Int, getInterface.invoke(downstream) as String)
                        }
                    }
                        .onFailure { Log.e("TetheringPlatformCompat", "Unable to identify active downstreams", it) }
                        .getOrNull())
                    null
                }
                "equals" -> proxy === arguments?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "v2rayNG tethering upstream callback"
                else -> null
            }
        }
        return monitor.register(unregister = { unregister.invoke(service, callback) }) {
            register.invoke(service, executor, callback)
        }
    }

    fun startTethering(
        service: Any,
        type: Int,
        executor: Executor,
        timeoutSeconds: Long,
    ): Int {
        require(Build.VERSION.SDK_INT in Build.VERSION_CODES.TIRAMISU until Build.VERSION_CODES.BAKLAVA)
        // API 33-35 contain this callback API but keep all three participating types out of the
        // public SDK. Reflection prevents those hidden types from leaking into the stable app
        // contract. Delete this branch when the feature's minimum supported API becomes 36.
        val requestClass = Class.forName(TETHERING_REQUEST_CLASS)
        val requestBuilderClass = Class.forName(TETHERING_REQUEST_BUILDER_CLASS)
        val callbackClass = Class.forName(START_TETHERING_CALLBACK_CLASS)
        check(callbackClass.isInterface) { "Start tethering callback is not an interface" }
        val request = requestBuilderClass.getConstructor(Integer.TYPE).newInstance(type).let { builder ->
            requestBuilderClass.getMethod("build").invoke(builder)
        }
        val start = service.javaClass.getMethod("startTethering", requestClass, Executor::class.java, callbackClass)
        return awaitTetheringCallback(timeoutSeconds) { complete ->
            val callback = Proxy.newProxyInstance(
                TetheringPlatformCompat::class.java.classLoader,
                arrayOf(callbackClass),
            ) { proxy, method, arguments ->
                when (method.name) {
                    "onTetheringStarted" -> {
                        complete(ShizukuTetheringService.RESULT_OK)
                        null
                    }
                    "onTetheringFailed" -> {
                        complete((arguments?.firstOrNull() as? Number)?.toInt() ?: ShizukuTetheringService.RESULT_INTERNAL_ERROR)
                        null
                    }
                    "equals" -> proxy === arguments?.firstOrNull()
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "v2rayNG start tethering callback"
                    else -> null
                }
            }
            start.invoke(service, request, executor, callback)
        }
    }

    // The service performs the shared postcondition check after this legacy API returns, so
    // Android 13-15 follows the same single bounded wait as newer releases.
    fun stopTethering(service: Any, type: Int): Int {
        require(Build.VERSION.SDK_INT in Build.VERSION_CODES.TIRAMISU until Build.VERSION_CODES.BAKLAVA)
        service.javaClass.getMethod("stopTethering", Integer.TYPE).invoke(service, type)
        return ShizukuTetheringService.RESULT_OK
    }

    private const val TETHERING_EVENT_CALLBACK_CLASS =
        "android.net.TetheringManager\$TetheringEventCallback"
    private const val TETHERING_REQUEST_CLASS = "android.net.TetheringManager\$TetheringRequest"
    private const val TETHERING_REQUEST_BUILDER_CLASS =
        "android.net.TetheringManager\$TetheringRequest\$Builder"
    private const val START_TETHERING_CALLBACK_CLASS =
        "android.net.TetheringManager\$StartTetheringCallback"
    private const val TRANSPORT_TEST = 7
}

internal sealed interface TetheringUpstream {
    // No selected network yet, or its interface lookup is still in progress.
    data object Awaiting : TetheringUpstream
    data object Unverified : TetheringUpstream
    data class Resolved(val interfaceName: String) : TetheringUpstream

    // LinkProperties reports one interface name, not a list of interchangeable interfaces.
    fun matches(expectedInterface: String?): Boolean =
        this is Resolved && !expectedInterface.isNullOrBlank() && interfaceName == expectedInterface

    fun startResult(expectedInterface: String, rejectedDuringStart: Boolean): Int = when {
        rejectedDuringStart -> ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM
        this == Awaiting -> ShizukuTetheringService.RESULT_ROUTING_FAILED
        matches(expectedInterface) -> ShizukuTetheringService.RESULT_OK
        else -> ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM
    }
}

/** Resolve the currently selected network, never apply a delayed lookup to its replacement. */
internal class TetheringUpstreamResolver<N : Any>(
    private val lookup: (N) -> String?,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val onChanged: () -> Unit,
) {
    private class Selection(val state: TetheringUpstream = TetheringUpstream.Awaiting)
    private val selection = AtomicReference(Selection())
    val current: TetheringUpstream get() = selection.get().state

    fun selected(network: N?) {
        val pending = Selection()
        selection.set(pending)
        schedule(0) {
            if (network == null) {
                if (selection.get() === pending) onChanged()
            } else {
                resolve(pending, network, RESOLVE_RETRIES)
            }
        }
    }

    private fun resolve(pending: Selection, network: N, retriesLeft: Int) {
        if (selection.get() !== pending) return
        val name = runCatching { lookup(network) }.getOrNull()?.takeIf { it.isNotBlank() }
        if (name == null && retriesLeft > 0) {
            schedule(RESOLVE_RETRY_MS) { resolve(pending, network, retriesLeft - 1) }
            return
        }
        val state = if (name == null) TetheringUpstream.Unverified else TetheringUpstream.Resolved(name)
        if (selection.compareAndSet(pending, Selection(state))) onChanged()
    }

    private companion object {
        const val RESOLVE_RETRIES = 4
        const val RESOLVE_RETRY_MS = 100L
    }
}

internal class TetheringUpstreamMonitor(
    lookup: (Network) -> String?,
    private val onChanged: () -> Unit,
    private val worker: ScheduledExecutorService,
) : AutoCloseable {
    constructor(connectivityManager: ConnectivityManager, onChanged: () -> Unit) : this(
        { connectivityManager.getLinkProperties(it)?.interfaceName }, onChanged,
        Executors.newSingleThreadScheduledExecutor { command ->
            Thread(command, "TetheringUpstreamMonitor").apply { isDaemon = true }
        },
    )

    private val interfaces = AtomicReference<List<ActiveTetheringInterface>?>(null)
    private val interfacesReceived = CountDownLatch(1)
    private val closed = AtomicBoolean()
    private var unregister: () -> Unit = {}
    private val resolver = TetheringUpstreamResolver(lookup, ::schedule, onChanged)
    val upstream: TetheringUpstream get() = resolver.current
    val currentInterfaces: List<ActiveTetheringInterface>?
        get() = interfaces.get()

    fun onUpstreamChanged(network: Network?) = resolver.selected(network)

    fun onInterfacesChanged(snapshot: List<ActiveTetheringInterface>?) {
        interfaces.set(snapshot)
        interfacesReceived.countDown()
        schedule(0, onChanged)
    }

    fun register(unregister: () -> Unit, register: () -> Unit) = apply {
        try {
            register()
        } catch (error: Throwable) {
            close()
            throw error
        }
        this.unregister = unregister
    }

    private fun schedule(delayMillis: Long, action: () -> Unit) {
        if (!closed.get()) runCatching { worker.schedule({ if (!closed.get()) action() }, delayMillis, TimeUnit.MILLISECONDS) }
    }

    fun awaitInterfaces(timeoutSeconds: Long): List<ActiveTetheringInterface> {
        check(interfacesReceived.await(timeoutSeconds, TimeUnit.SECONDS)) { "Timed out reading tethered interfaces" }
        return checkNotNull(currentInterfaces) { "Unable to identify active tethering interfaces" }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching(unregister)
        worker.shutdownNow()
    }
}

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
internal fun usesPublicTetheringApi(): Boolean = isPublicTetheringApiLevel(Build.VERSION.SDK_INT)

internal fun isPublicTetheringApiLevel(sdkInt: Int): Boolean = sdkInt >= Build.VERSION_CODES.BAKLAVA

/** Only for platform requests with a result callback; emergency Stop must not block. */
internal fun awaitTetheringCallback(timeoutSeconds: Long, request: ((Int) -> Unit) -> Unit): Int {
    val received = CountDownLatch(1)
    var result = ShizukuTetheringService.RESULT_INTERNAL_ERROR
    request {
        result = it
        received.countDown()
    }
    return if (received.await(timeoutSeconds, TimeUnit.SECONDS)) result else ShizukuTetheringService.RESULT_INTERNAL_ERROR
}

internal data class ActiveTetheringInterface(
    val type: Int,
    val name: String,
)

internal fun tetheringTypeBit(type: Int): Int = if (type in 0..30) 1 shl type else 0
