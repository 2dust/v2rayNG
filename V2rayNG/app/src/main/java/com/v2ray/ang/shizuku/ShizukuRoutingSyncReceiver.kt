package com.v2ray.ang.shizuku

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.DeadObjectException
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.HotspotRoutingSync
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ShizukuSyncReceiver"

/** Relays app-core lifecycle updates to the shell-owned Shizuku UserService over Binder. */
class ShizukuRoutingSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.setExtrasClassLoader(HotspotRoutingSync::class.java.classLoader)
        val update = intent.serializable<HotspotRoutingSync>("content") ?: run {
            LogUtil.w(TAG, "Ignoring malformed hotspot synchronization broadcast")
            return
        }
        val pendingResult = goAsync()
        val finished = AtomicBoolean()
        ShizukuRoutingSyncDispatcher.enqueue(update, intent.coreTetheringLease()) {
            if (finished.compareAndSet(false, true)) pendingResult.finish()
        }
    }
}

/** Keeps updates ordered across the normal core's stop/start process boundary. */
private object ShizukuRoutingSyncDispatcher {
    private data class PendingUpdate(
        val update: HotspotRoutingSync,
        val coreLease: ICoreTetheringLease?,
        val finish: () -> Unit,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = ArrayDeque<PendingUpdate>()

    fun enqueue(update: HotspotRoutingSync, coreLease: ICoreTetheringLease?, finish: () -> Unit) {
        if (update.event == HotspotRoutingSync.EVENT_HOTSPOT_ROLLED_BACK ||
            update.event == HotspotRoutingSync.EVENT_HOTSPOT_ROLLBACK_PENDING
        ) {
            // The shell may already have exited. Persist the result without binding back to it.
            scope.launch(Dispatchers.IO) {
                try {
                    persistHotspotRollback(update.token, update.event == HotspotRoutingSync.EVENT_HOTSPOT_ROLLED_BACK)
                } catch (error: Exception) {
                    LogUtil.e(TAG, "Unable to save hotspot rollback", error)
                } finally {
                    finish()
                }
            }
            return
        }
        scope.launch {
            queue.addLast(PendingUpdate(update, coreLease, finish))
            // Only the first enqueue starts a drain. Keep its update at the head even while
            // suspended in Binder so a later enqueue cannot start a competing drain.
            if (queue.size == 1) drain()
        }
    }

    private suspend fun drain() {
        var retried = false
        try {
            while (queue.isNotEmpty()) {
                val pending = queue.first()
                val connection = TetheringServiceConnection.connect() ?: run {
                    LogUtil.w(TAG, "Unable to connect to Shizuku tethering service")
                    return
                }
                val result = withContext(Dispatchers.IO) { runCatching { forward(connection.service, pending) } }
                if (result.exceptionOrNull() is DeadObjectException && !retried) {
                    // An older IPC can fail after the binding already recovered.
                    TetheringServiceConnection.invalidate(connection)
                    retried = true
                    continue
                }
                result.onFailure { LogUtil.e(TAG, "Unable to forward hotspot synchronization", it) }
                queue.removeFirst().finish()
                retried = false
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            LogUtil.e(TAG, "Hotspot synchronization queue could not drain", error)
        } finally {
            while (queue.isNotEmpty()) queue.removeFirst().finish()
        }
    }

    private fun forward(service: IShizukuTetheringService, pending: PendingUpdate) {
        val update = pending.update
        val intent = TetheringSyncIntent.fromStored(MmkvManager.decodeSettingsString(AppConfig.PREF_SHIZUKU_SYNC_TOKEN))
        if (intent == null || intent.token != update.token) return
        // These are one-way calls. The UserService owns the lengthy work; finish this broadcast
        // after handoff rather than holding PendingResult across native startup and Android retries.
        when (update.event) {
            HotspotRoutingSync.EVENT_CORE_STOPPING -> update.previousLaunchId?.let {
                service.notifyCoreStopping(update.token, it)
            }
            HotspotRoutingSync.EVENT_CORE_STARTED -> {
                val snapshot = requireNotNull(update.snapshot) { "Core-start update has no snapshot" }
                val coreLease = requireNotNull(pending.coreLease) {
                    "Core-start update has no protected-network lease"
                }
                val launchId = requireNotNull(snapshot.launchId)
                val applyRequestId = update.applyRequestId ?: return
                val saved = reconcileSavedTetheringIntent(service, coreLease, update.token) {
                    // Reconciliation can wait for real downstream shutdown. Do not hold an
                    // Android broadcast open for that transition; the saved command can retry.
                    pending.finish()
                }
                if (saved?.isPending == true) return
                if (saved == null || !snapshot.vpnMode) {
                    coreLease.confirmRoutingLaunch(update.token, launchId, applyRequestId)
                    return
                }
                val parameters = HotspotRoutingConfig.parametersFromSnapshot(snapshot)
                service.synchronizeRouting(
                    update.token,
                    parameters.useHev,
                    parameters.profileName,
                    parameters.dnsServers.toTypedArray(),
                    parameters.ipv6Enabled,
                    parameters.xudpKey,
                    parameters.launchId,
                    coreLease,
                    applyRequestId,
                )
            }
            HotspotRoutingSync.EVENT_CORE_START_FAILED -> update.previousLaunchId?.let {
                service.notifyCoreStartFailed(update.token, it, update.detail)
            }
            HotspotRoutingSync.EVENT_RECONCILE ->
                reconcileSavedTetheringIntent(service, pending.coreLease, update.token, retainPaused = true, beforeReconcile = pending.finish)
            else -> error("Unknown hotspot synchronization event ${update.event}")
        }
        LogUtil.i(TAG, "Handed off hotspot sync event ${update.event}")
    }
}
