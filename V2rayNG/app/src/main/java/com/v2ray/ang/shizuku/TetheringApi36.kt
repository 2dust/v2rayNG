package com.v2ray.ang.shizuku

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.TetheringInterface
import android.net.TetheringManager
import android.os.Build
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor

/** Keeps API 36-only tethering types out of classes loaded on Android 13 through 15. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal object TetheringApi36 {
    fun getManager(context: Context): TetheringManager =
        requireNotNull(context.getSystemService(TetheringManager::class.java)) {
            "TetheringManager is unavailable"
        }

    fun observeUpstream(
        service: Any,
        connectivityManager: ConnectivityManager,
        executor: Executor,
        onChanged: () -> Unit,
    ): TetheringUpstreamMonitor {
        val manager = service as TetheringManager
        val monitor = TetheringUpstreamMonitor(connectivityManager, onChanged)
        val callback = UpstreamCallback(monitor)
        return monitor.register(unregister = { manager.unregisterTetheringEventCallback(callback) }) {
            manager.registerTetheringEventCallback(executor, callback)
        }
    }

    fun startTethering(
        service: Any,
        type: Int,
        executor: Executor,
        timeoutSeconds: Long,
    ): Int = awaitTetheringCallback(timeoutSeconds) { complete ->
        val manager = service as TetheringManager
        manager.startTethering(
            TetheringManager.TetheringRequest.Builder(type).build(),
            executor,
            object : TetheringManager.StartTetheringCallback {
                override fun onTetheringStarted() {
                    complete(ShizukuTetheringService.RESULT_OK)
                }

                override fun onTetheringFailed(error: Int) {
                    complete(error)
                }
            },
        )
    }

    fun stopTethering(
        service: Any,
        type: Int,
        executor: Executor,
        timeoutSeconds: Long,
    ): Int = awaitTetheringCallback(timeoutSeconds) { complete ->
        requestStopTethering(service, type, executor, complete)
    }

    /** Dispatch without waiting, so emergency shutdown can stop every downstream immediately. */
    fun requestStopTethering(service: Any, type: Int, executor: Executor, onResult: (Int) -> Unit) {
        val manager = service as TetheringManager
        val request = TetheringManager.TetheringRequest.Builder(type).build()
        manager.stopTethering(
            request,
            executor,
            object : TetheringManager.StopTetheringCallback {
                override fun onStopTetheringSucceeded() {
                    onResult(ShizukuTetheringService.RESULT_OK)
                }

                override fun onStopTetheringFailed(error: Int) {
                    onResult(error)
                }
            },
        )
    }

    private class UpstreamCallback(
        private val monitor: TetheringUpstreamMonitor,
    ) : TetheringManager.TetheringEventCallback {
        override fun onTetheredInterfacesChanged(interfaces: Set<TetheringInterface>) {
            monitor.onInterfacesChanged(interfaces.map { ActiveTetheringInterface(it.type, it.`interface`) })
        }

        /**
         * API 36 made callback registration public, but kept this callback member @SystemApi.
         * The framework invokes this same binary signature on the typed callback, so no reflection
         * is needed. Replace it with a normal `override` only after the compile SDK exposes
         * `onUpstreamChanged(Network?)`; remove it entirely only if upstream identity is no longer
         * part of the fail-closed safety check.
         */
        @Keep
        @Suppress("unused")
        fun onUpstreamChanged(network: Network?) {
            monitor.onUpstreamChanged(network)
        }
    }
}
