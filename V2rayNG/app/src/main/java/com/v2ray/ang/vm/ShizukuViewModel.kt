package com.v2ray.ang.vm

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.HotspotRoutingSnapshot
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.extension.toastInfo
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.shizuku.HotspotRoutingConfig
import com.v2ray.ang.shizuku.ICoreTetheringLease
import com.v2ray.ang.shizuku.IShizukuTetheringService
import com.v2ray.ang.shizuku.ITetheringStatusListener
import com.v2ray.ang.shizuku.ShizukuTetheringService
import com.v2ray.ang.shizuku.TetheringMode
import com.v2ray.ang.shizuku.TetheringServiceConnection
import com.v2ray.ang.shizuku.TetheringStatusSnapshot
import com.v2ray.ang.shizuku.TetheringSyncIntent
import com.v2ray.ang.shizuku.coreTetheringLease
import com.v2ray.ang.shizuku.reconcileSavedTetheringIntent
import com.v2ray.ang.ui.mobile.ShizukuAction
import com.v2ray.ang.ui.mobile.ShizukuStatus
import com.v2ray.ang.ui.mobile.TetheringOperation
import com.v2ray.ang.ui.mobile.TetheringUiState
import com.v2ray.ang.ui.mobile.operationFor
import com.v2ray.ang.ui.mobile.withCoreSnapshot
import com.v2ray.ang.ui.mobile.withServiceConnection
import com.v2ray.ang.ui.mobile.withTetheringStatus
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

internal class ShizukuViewModel(application: Application) : BaseViewModel(application) {
    private val _uiState = MutableStateFlow(TetheringUiState())
    val uiState: StateFlow<TetheringUiState> = _uiState.asStateFlow()

    private var connected: TetheringServiceConnection.State.Connected? = null
    private val tetheringService get() = connected?.service
    private var operationJob: Job? = null
    private var operationGeneration = 0L
    private var statusRefreshPending = false
    private var snapshotWaiter: SnapshotRequest? = null
    private var latestSnapshotRequestId: String? = null
    private var bindingJob: Job? = null
    // Rearm after a successful status read, not just a connection that could die immediately.
    private var reconnectAfterDisconnect = true

    private val statusListener = object : ITetheringStatusListener.Stub() {
        override fun onStatusChanged() {
            // Platform callbacks and core synchronization can change the shell-side state while
            // this screen is idle. Refresh from that source of truth instead of polling it.
            viewModelScope.launch { refreshTetheringStatus() }
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        viewModelScope.launch { refreshShizukuStatus() }
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        viewModelScope.launch {
            clearServiceState()
            refreshShizukuStatus()
        }
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
            viewModelScope.launch {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    toastSuccess(R.string.shizuku_permission_granted)
                } else {
                    toastError(R.string.shizuku_permission_denied)
                }
                refreshShizukuStatus()
            }
        }
    }

    private val coreStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING,
                AppConfig.MSG_STATE_START_SUCCESS -> {
                    // A running core may be in proxy or root mode. Wait for its snapshot.
                    _uiState.update { it.copy(vpnRunning = false) }
                    requestCoreSnapshotAsync()
                }

                AppConfig.MSG_STATE_NOT_RUNNING,
                AppConfig.MSG_STATE_STOP_SUCCESS,
                AppConfig.MSG_STATE_START_FAILURE -> {
                    latestSnapshotRequestId = null
                    snapshotWaiter?.reply?.complete(CoreRoutingSnapshot(HotspotRoutingSnapshot(), null))
                    _uiState.update { it.copy(vpnRunning = false) }
                }

                AppConfig.MSG_HOTSPOT_CONFIG_RESPONSE -> {
                    val requestId = intent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID) ?: return
                    val snapshot = intent.serializable<HotspotRoutingSnapshot>("content")
                        ?: HotspotRoutingSnapshot()
                    if (latestSnapshotRequestId == requestId) _uiState.update { it.withCoreSnapshot(snapshot) }
                    snapshotWaiter?.takeIf { it.id == requestId }?.reply?.complete(
                        CoreRoutingSnapshot(snapshot, intent.coreTetheringLease()),
                    )
                }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            app,
            coreStateReceiver,
            IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY),
            // The response carries the Binder that owns the protected test network.
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        viewModelScope.launch {
            TetheringServiceConnection.state.collect { state ->
                val previous = connected ?: return@collect
                if (state === previous) return@collect
                clearServiceState()
                if (reconnectAfterDisconnect) {
                    reconnectAfterDisconnect = false
                    refreshShizukuStatus()
                }
            }
        }
    }

    fun onResume() {
        MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "")
        viewModelScope.launch { refreshShizukuStatus() }
    }

    fun onAction(action: ShizukuAction) {
        when (action) {
            ShizukuAction.RequestPermission -> requestShizukuPermission()
            is ShizukuAction.Toggle -> toggle(action.mode)
        }
    }

    private fun requestCoreSnapshotAsync(requestId: String = Utils.getUuid()) {
        latestSnapshotRequestId = requestId
        MessageHelper.sendMsg2Service(app, AppConfig.MSG_QUERY_HOTSPOT_CONFIG, "", requestId)
    }

    private suspend fun refreshShizukuStatus() {
        val status = getShizukuStatus()
        _uiState.update { it.copy(shizukuStatus = status) }
        if (status != ShizukuStatus.READY) {
            clearServiceState()
            return
        }
        if (tetheringService == null) bindUserService() else refreshTetheringStatus()
    }

    private suspend fun getShizukuStatus(): ShizukuStatus = withContext(Dispatchers.IO) {
        if (!shizukuCall("check Binder", false) { Shizuku.pingBinder() }) {
            return@withContext if (isPackageInstalled(ShizukuProvider.MANAGER_APPLICATION_ID)) {
                ShizukuStatus.NOT_RUNNING
            } else {
                ShizukuStatus.NOT_INSTALLED
            }
        }
        if (shizukuCall("check server version", true) { Shizuku.isPreV11() }) {
            return@withContext ShizukuStatus.UNSUPPORTED
        }
        val permissionGranted = shizukuCall("check permission", false) {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }
        if (permissionGranted) return@withContext ShizukuStatus.READY

        if (shizukuCall("check permission rationale", false) {
                Shizuku.shouldShowRequestPermissionRationale()
            }) {
            ShizukuStatus.PERMISSION_DENIED
        } else {
            ShizukuStatus.PERMISSION_REQUIRED
        }
    }

    private fun requestShizukuPermission() {
        viewModelScope.launch {
            when (val status = getShizukuStatus()) {
                ShizukuStatus.PERMISSION_REQUIRED -> runCatching {
                    Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                }.onFailure {
                    logUiFailure("permission", "request permission", it)
                    toastError(R.string.shizuku_operation_failed)
                    refreshShizukuStatus()
                }

                ShizukuStatus.PERMISSION_DENIED -> {
                    // Shizuku's permanent denial suppresses the permission dialog.
                    runCatching {
                        app.startActivity(
                            Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_LAUNCHER)
                                .setPackage(ShizukuProvider.MANAGER_APPLICATION_ID)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        logUiFailure("permission", "open Shizuku manager", it)
                        toastError(R.string.shizuku_status_permission_manage)
                    }
                }

                ShizukuStatus.READY -> refreshShizukuStatus()
                else -> {
                    toastError(status.statusRes)
                    refreshShizukuStatus()
                }
            }
        }
    }

    private fun bindUserService() {
        if (_uiState.value.operation == TetheringOperation.CONNECTING) return
        _uiState.update { it.copy(operation = TetheringOperation.CONNECTING) }

        bindingJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            for (attempt in 0..1) {
                val connection = TetheringServiceConnection.connect()
                if (connection != null && TetheringServiceConnection.state.value === connection) {
                    bindingJob = null
                    connected = connection
                    _uiState.update { it.withServiceConnection(true) }
                    shizukuCall("register status listener", Unit) { connection.service.setStatusListener(statusListener) }
                    withContext(Dispatchers.IO) {
                        shizukuCall("reconcile saved routing intent", Unit) {
                            reconcileSavedTetheringIntent(connection.service, null)
                        }
                    }
                    if (connected !== connection) return@launch
                    MessageHelper.sendMsg2Service(app, AppConfig.MSG_SYNC_HOTSPOT_CONFIG, "")
                    refreshTetheringStatus()
                    return@launch
                }
                val status = getShizukuStatus()
                _uiState.update { it.copy(shizukuStatus = status) }
                if (status != ShizukuStatus.READY || attempt == 1) break
                delay(USER_SERVICE_RETRY_DELAY_MS)
            }
            bindingJob = null
            clearServiceState()
            if (_uiState.value.shizukuStatus == ShizukuStatus.READY) toastError(R.string.shizuku_operation_failed)
        }
        bindingJob?.start()
    }

    private fun refreshTetheringStatus() {
        val service = tetheringService ?: return
        if (_uiState.value.operation.isToggleInProgress) return
        if (operationJob != null) {
            statusRefreshPending = true
            return
        }
        statusRefreshPending = false
        val generation = ++operationGeneration
        _uiState.update { if (it.statusUnavailable) it else it.copy(operation = TetheringOperation.CHECKING) }
        operationJob = viewModelScope.launch {
            val ipv6Enabled = withContext(Dispatchers.IO) {
                MmkvManager.decodeSettingsBool(AppConfig.PREF_IPV6_ENABLED) == true
            }
            val status = readTetheringStatus(service, ipv6Enabled) ?: run {
                if (generation != operationGeneration) return@launch
                _uiState.update { it.withTetheringStatus(null, ipv6Enabled) }
                delay(USER_SERVICE_RETRY_DELAY_MS)
                readTetheringStatus(service, ipv6Enabled)
            }
            if (generation != operationGeneration) return@launch
            _uiState.update { it.withTetheringStatus(status, ipv6Enabled) }
            operationJob = null
            if (status != null) reconnectAfterDisconnect = true
            when (status?.warning) {
                ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM ->
                    localizedContext.toastInfo(R.string.shizuku_tethering_wrong_upstream)
                ShizukuTetheringService.RESULT_STOP_UNCONFIRMED ->
                    localizedContext.toastInfo(R.string.shizuku_tethering_stop_unconfirmed)
                ShizukuTetheringService.RESULT_ROUTING_FAILED ->
                    showRoutingError(ShizukuTetheringService.RESULT_ROUTING_FAILED)
            }
            if (statusRefreshPending) refreshTetheringStatus()
        }
    }

    private suspend fun readTetheringStatus(
        service: IShizukuTetheringService,
        ipv6Enabled: Boolean,
    ): TetheringStatusSnapshot? = withContext(Dispatchers.IO) {
        try {
            service.getStatus(ipv6Enabled)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            logUiFailure("status", "read UserService status", error)
            null
        }
    }

    private fun toggle(mode: TetheringMode) {
        val operation = _uiState.value.operationFor(mode) ?: return
        val enable = _uiState.value.mode == null
        launchOperation(operation) { service ->
            val result = (if (enable) startRouting(service, mode) else stopRouting(service)) ?: return@launchOperation
            when (result) {
                ShizukuTetheringService.RESULT_OK -> toastSuccess(
                    when (mode) {
                        TetheringMode.USB -> if (enable) R.string.shizuku_routing_enabled else R.string.shizuku_routing_disabled
                        TetheringMode.HOTSPOT -> if (enable) R.string.shizuku_hotspot_enabled else R.string.shizuku_hotspot_disabled
                    }
                )
                ShizukuTetheringService.RESULT_WAITING_FOR_CORE ->
                    localizedContext.toastInfo(R.string.shizuku_routing_status_waiting)
                ShizukuTetheringService.RESULT_UNPROTECTED_UPSTREAM -> Unit // The service reports the warning in its status.
                ShizukuTetheringService.RESULT_STOP_UNCONFIRMED ->
                    localizedContext.toastInfo(R.string.shizuku_tethering_stop_unconfirmed)
                else -> if (enable && mode == TetheringMode.HOTSPOT) {
                    toastError(getString(R.string.shizuku_hotspot_operation_failed, result))
                } else showRoutingError(result)
            }
        }
    }

    private fun launchOperation(
        operation: TetheringOperation,
        action: suspend (IShizukuTetheringService) -> Unit,
    ) {
        val service = tetheringService ?: return
        val generation = cancelCurrentOperation()
        _uiState.update { it.copy(operation = operation) }
        operationJob = viewModelScope.launch {
            try {
                action(service)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                logUiFailure("operation", operation.name, error)
                toastError(R.string.shizuku_operation_failed)
            } finally {
                if (generation == operationGeneration) {
                    operationJob = null
                    _uiState.update { it.copy(operation = TetheringOperation.NONE) }
                    refreshTetheringStatus()
                }
            }
        }
    }

    private suspend fun callService(operation: String, action: () -> Int): Int = withContext(Dispatchers.IO) {
        // A reopened screen must not overtake an old screen's pending remote operation and its
        // token bookkeeping. This process-wide ordering never blocks the UI thread.
        synchronized(TetheringSyncIntent.operationLock) {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                logUiFailure("Binder", operation, error)
                ShizukuTetheringService.RESULT_INTERNAL_ERROR
            }
        }
    }

    // Null means the local failure was already reported; do not replace it with a generic error.
    private suspend fun startRouting(service: IShizukuTetheringService, mode: TetheringMode): Int? {
        val core = requestCoreSnapshot() ?: run {
            toastError(R.string.shizuku_routing_snapshot_timeout)
            return null
        }
        val snapshot = core.snapshot
        if (!snapshot.running || !snapshot.vpnMode) {
            toastError(R.string.shizuku_routing_status_start_v2ray)
            return null
        }
        val parameters = try {
            withContext(Dispatchers.Default) {
                HotspotRoutingConfig.parametersFromSnapshot(snapshot)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            logUiFailure("configuration", "prepare tethering parameters", error)
            toastError(R.string.shizuku_routing_snapshot_timeout)
            return null
        }
        val coreLease = core.lease ?: run {
            toastError(R.string.shizuku_operation_failed)
            return null
        }

        return callService("start routing") {
            val previousToken = MmkvManager.decodeSettingsString(AppConfig.PREF_SHIZUKU_SYNC_TOKEN).orEmpty()
            val token = mode.sessionToken(Utils.getUuid())
            check(MmkvManager.encodeSettings(AppConfig.PREF_SHIZUKU_SYNC_TOKEN, TetheringSyncIntent.starting(token))) {
                "Unable to persist tethering start intent"
            }
            // An IPC exception is ambiguous; leave Starting in place, not an enabled token
            // that a fresh service could adopt. An explicit rejection restores the old intent.
            val result = service.startRouting(
                parameters.useHev, parameters.profileName, parameters.dnsServers.toTypedArray(),
                parameters.ipv6Enabled, parameters.xudpKey, token, parameters.launchId, coreLease,
            )
            val started = result == ShizukuTetheringService.RESULT_OK || result == ShizukuTetheringService.RESULT_WAITING_FOR_CORE
            val storedToken = when {
                started -> token
                result == ShizukuTetheringService.RESULT_STOP_PENDING ->
                    TetheringSyncIntent.stopping(TetheringSyncIntent.fromStored(previousToken)?.token ?: token)
                else -> previousToken
            }
            check(MmkvManager.encodeSettings(AppConfig.PREF_SHIZUKU_SYNC_TOKEN, storedToken)) {
                "Unable to persist tethering start result"
            }
            if (started) {
                // A launch update emitted before Start was confirmed may have been suppressed.
                MessageHelper.sendMsg2Service(app, AppConfig.MSG_SYNC_HOTSPOT_CONFIG, "")
            }
            result
        }
    }

    private suspend fun stopRouting(service: IShizukuTetheringService): Int = callService("stop routing") {
        // Binder calls cannot be cancelled once submitted. Commit their bookkeeping in the same
        // IO block, before dispatching back to a ViewModel which may already have been cleared.
        TetheringSyncIntent.fromStored(MmkvManager.decodeSettingsString(AppConfig.PREF_SHIZUKU_SYNC_TOKEN))
            ?.let {
                if (!MmkvManager.encodeSettings(AppConfig.PREF_SHIZUKU_SYNC_TOKEN, it.stopping())) {
                    LogUtil.w(AppConfig.TAG, "Unable to persist tethering stop intent")
                }
            }
        service.stopRouting().also { result ->
            if (result == ShizukuTetheringService.RESULT_OK) MmkvManager.encodeSettings(AppConfig.PREF_SHIZUKU_SYNC_TOKEN, "")
        }
    }

    private suspend fun requestCoreSnapshot(): CoreRoutingSnapshot? {
        val waiter = SnapshotRequest(Utils.getUuid(), CompletableDeferred())
        snapshotWaiter?.reply?.cancel()
        snapshotWaiter = waiter
        requestCoreSnapshotAsync(waiter.id)
        return try {
            withTimeoutOrNull(CORE_SNAPSHOT_TIMEOUT_MS) { waiter.reply.await() }
        } finally {
            if (snapshotWaiter === waiter) snapshotWaiter = null
        }
    }

    private fun showRoutingError(result: Int) {
        toastError(
            getString(
                R.string.shizuku_routing_operation_failed,
                result,
                getString(R.string.shizuku_operation_failed)
            )
        )
    }

    private fun cancelCurrentOperation(): Long {
        operationGeneration++
        operationJob?.cancel()
        operationJob = null
        return operationGeneration
    }

    private fun clearServiceState() {
        bindingJob?.cancel()
        bindingJob = null
        cancelCurrentOperation()
        statusRefreshPending = false
        connected = null
        _uiState.update { it.withServiceConnection(false) }
    }

    private fun isPackageInstalled(packageName: String): Boolean = try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        app.packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    } catch (error: Throwable) {
        logUiFailure("status", "query Shizuku package", error)
        false
    }

    private fun <T> shizukuCall(operation: String, default: T, action: () -> T): T = try {
        action()
    } catch (error: Throwable) {
        logUiFailure("status", operation, error)
        default
    }

    private fun logUiFailure(phase: String, operation: String, error: Throwable) {
        LogUtil.e(
            AppConfig.TAG,
            "Shizuku tethering failure: component=ui phase=$phase operation=$operation",
            error,
        )
    }

    override fun onCleared() {
        cancelCurrentOperation()
        snapshotWaiter?.reply?.cancel()
        runCatching { app.unregisterReceiver(coreStateReceiver) }
            .onFailure { logUiFailure("cleanup", "unregister core-state receiver", it) }
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
            .onFailure { logUiFailure("cleanup", "remove Binder-received listener", it) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
            .onFailure { logUiFailure("cleanup", "remove Binder-dead listener", it) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
            .onFailure { logUiFailure("cleanup", "remove permission listener", it) }
        runCatching { tetheringService?.setStatusListener(null) }
            .onFailure { logUiFailure("cleanup", "clear status listener", it) }
        // The background sync receiver still uses the shared binding after the screen closes.
        connected = null
    }

    private data class SnapshotRequest(val id: String, val reply: CompletableDeferred<CoreRoutingSnapshot>)

    private data class CoreRoutingSnapshot(
        val snapshot: HotspotRoutingSnapshot,
        val lease: ICoreTetheringLease?,
    )

    companion object {
        private const val SHIZUKU_PERMISSION_REQUEST_CODE = 1001
        private const val CORE_SNAPSHOT_TIMEOUT_MS = 5_000L
        private const val USER_SERVICE_RETRY_DELAY_MS = 500L
    }
}
