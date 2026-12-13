package com.arista.vpn.vm

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.ConnectionTestResult
import com.arista.vpn.dto.GroupMapItem
import com.arista.vpn.dto.LocateTarget
import com.arista.vpn.dto.RealPingResult
import com.arista.vpn.dto.TestServiceMessage
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.dto.entities.ServerAffiliationInfo
import com.arista.vpn.dto.entities.ServersCache
import com.arista.vpn.dto.entities.SubscriptionCache
import com.arista.vpn.dto.entities.SubscriptionItem
import com.arista.vpn.extension.delay
import com.arista.vpn.extension.isComplexType
import com.arista.vpn.extension.matchesPattern
import com.arista.vpn.extension.serializable
import com.arista.vpn.handler.AngConfigManager
import com.arista.vpn.handler.AristaConfigRepository
import com.arista.vpn.handler.MmkvManager
import com.arista.vpn.handler.SettingsManager
import com.arista.vpn.handler.SubscriptionUpdater
import com.arista.vpn.helper.MessageHelper
import com.arista.vpn.ui.mobile.main.MainAction
import com.arista.vpn.ui.mobile.main.MainServiceEvent
import com.arista.vpn.ui.mobile.main.MainStatus
import com.arista.vpn.ui.mobile.main.MainTestRequests
import com.arista.vpn.ui.mobile.main.MainUiState
import com.arista.vpn.ui.mobile.main.component.ServerGroupUiState
import com.arista.vpn.ui.mobile.main.component.ServerRowUiModel
import com.arista.vpn.ui.mobile.main.component.buildServerRowUiModel
import com.arista.vpn.util.LogUtil
import com.arista.vpn.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.PatternSyntaxException

internal fun locateProfileGroupId(subscriptionId: String, groups: List<GroupMapItem>): String? {
    // A blank ID in an imported profile means Default; a blank UI group ID means All.
    val groupId = subscriptionId.ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }
    return groupId.takeIf { id -> groups.any { it.id == id } }
}

private fun applyTestDelayResults(
    servers: List<ServersCache>,
    updates: Map<String, Long>,
): List<ServersCache> = servers.map { server ->
    val delayMillis = updates[server.guid]
    if (delayMillis == null || delayMillis == server.testDelayMillis) {
        server
    } else {
        server.copy(testDelayMillis = delayMillis)
    }
}

private fun applyTestDelayResultsToRows(
    rows: List<ServerRowUiModel>,
    updates: Map<String, Long>,
): List<ServerRowUiModel> = rows.map { row ->
    val delayMillis = updates[row.guid]
    if (delayMillis == null || delayMillis == row.testDelayMillis) {
        row
    } else {
        row.copy(testDelayMillis = delayMillis)
    }
}

class MainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // Probe results are finite and must remain lossless until the ViewModel coalesces them.
    private val mainServiceEventChannel = Channel<MainServiceEvent>(Channel.UNLIMITED)

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val safeIntent = intent ?: return
            val requestId = safeIntent.getStringExtra(MessageHelper.EXTRA_REQUEST_ID).orEmpty()
            val event = when (safeIntent.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING -> MainServiceEvent.StateRunning
                AppConfig.MSG_STATE_NOT_RUNNING -> MainServiceEvent.StateNotRunning
                AppConfig.MSG_STATE_START_SUCCESS -> MainServiceEvent.StateStartSuccess
                AppConfig.MSG_STATE_START_FAILURE -> MainServiceEvent.StateStartFailure(
                    safeIntent.getStringExtra("content")
                )

                AppConfig.MSG_STATE_STOP_SUCCESS -> MainServiceEvent.StateStopSuccess
                AppConfig.MSG_STATE_STOP_FAILURE -> MainServiceEvent.StateStopFailure(
                    safeIntent.getStringExtra("content")
                )
                AppConfig.MSG_MEASURE_DELAY_RESULT -> safeIntent
                    .serializable<ConnectionTestResult>("content")
                    ?.let { MainServiceEvent.MeasureDelayResult(it, requestId) }

                AppConfig.MSG_MEASURE_DELAY_CANCEL -> MainServiceEvent.MeasureDelayCancelled(requestId)

                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> safeIntent
                    .serializable<RealPingResult>("content")
                    ?.let { MainServiceEvent.MeasureConfigSuccess(it, requestId) }

                AppConfig.MSG_MEASURE_CONFIG_NOTIFY -> MainServiceEvent.MeasureConfigNotify(
                    safeIntent.getStringExtra("content").orEmpty(), requestId
                )

                AppConfig.MSG_MEASURE_CONFIG_FINISH -> MainServiceEvent.MeasureConfigFinish(
                    requestId
                )

                AppConfig.MSG_MEASURE_CONFIG_CANCEL -> MainServiceEvent.MeasureConfigCancelled(requestId)

                AppConfig.MSG_SUB_UPDATE_FINISH -> MainServiceEvent.SubUpdateFinish

                else -> null
            }
            event?.let { mainServiceEventChannel.trySend(it) }
        }
    }

    private fun registerServiceReceiver() {
        runCatching {
            ContextCompat.registerReceiver(
                app,
                serviceReceiver,
                IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY),
                Utils.receiverFlags()
            )
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "")
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to register main service receiver", it)
        }
    }

    private fun unregisterServiceReceiver() {
        runCatching {
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_UNREGISTER_CLIENT, "")
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister service client", it)
        }
        runCatching {
            app.unregisterReceiver(serviceReceiver)
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister main service receiver", it)
        }
        mainServiceEventChannel.close()
    }

    // ---------- UI state ----------
    private val _uiState = MutableStateFlow(
        MainUiState(
            selectedGroupId = getSelectedSubscriptionId(),
            selectedGuid = getSelectServer(),
            confirmRemove = getConfirmRemove(),
            doubleColumnDisplay = getDoubleColumnDisplay(),
            searchQuery = savedStateHandle[SEARCH_QUERY_KEY] ?: ""
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // ---------- Keyword filtering ----------
    private var filterJob: Job? = null

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupUiFlows = ConcurrentHashMap<String, MutableStateFlow<ServerGroupUiState>>()
    private val groupServerFlows = ConcurrentHashMap<String, StateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null
    private var testResultFlushJob: Job? = null
    private val pendingTestResults = linkedMapOf<String, Long>()

    private val testRequests = MainTestRequests()
    private var bulkTestJob: Job? = null
    private val autoConnectRequestsChannel = Channel<String>(Channel.UNLIMITED)
    val autoConnectRequests = autoConnectRequestsChannel.receiveAsFlow()
    private var autoConnectCandidates: List<String> = emptyList()
    private var autoConnectIndex = 0
    private var autoConnectActive = false
    private var autoConnectRetryPending = false
    private var autoConnectRetryJob: Job? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    internal suspend fun awaitInitialProfilePage() = initialPageReady.await()

    // ---------- Service events ----------
    init {
        registerServiceReceiver()
        collectServiceEvents()
        setupGroupTab()
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            mainServiceEventChannel.receiveAsFlow().collect { event ->
                handleServiceEvent(event)
            }
        }
    }

    private fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false)
            MainServiceEvent.StateNotRunning -> updateRunningState(false, clearTestingText = false)
            MainServiceEvent.StateStartSuccess -> {
                autoConnectActive = false
                autoConnectCandidates = emptyList()
                autoConnectIndex = 0
                toastSuccess(R.string.toast_services_success)
                updateRunningState(true)
            }

            is MainServiceEvent.StateStartFailure -> {
                if (!event.message.isNullOrBlank()) {
                    toastError(event.message)
                } else {
                    toastError(R.string.toast_services_failure)
                }
                updateRunningState(false)
                if (autoConnectActive) {
                    autoConnectRetryPending = true
                    _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_retrying_server))) }
                }
            }

            is MainServiceEvent.StateStopFailure -> {
                cancelAutoConnect()
                updateRunningState(false)
                if (!event.message.isNullOrBlank()) {
                    toastError(event.message)
                } else {
                    toastError(R.string.toast_services_failure)
                }
            }

            MainServiceEvent.StateStopSuccess -> {
                updateRunningState(false)
                if (autoConnectActive && autoConnectRetryPending) {
                    autoConnectRetryPending = false
                    autoConnectRetryJob?.cancel()
                    autoConnectRetryJob = viewModelScope.launch {
                        delay(500)
                        if (autoConnectActive) startNextAutoConnectCandidate()
                    }
                }
            }
            is MainServiceEvent.MeasureDelayResult -> {
                if (!uiState.value.isRunning) return
                _uiState.update { it.copy(isTesting = false, status = MainStatus.ConnectionTest(event.result)) }
            }

            is MainServiceEvent.MeasureConfigSuccess -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                queueTestResult(event.result, request)
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                if (event.requestId == testRequests.bulk?.id) {
                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                val scheduledFlush = testResultFlushJob
                testResultFlushJob = viewModelScope.launch {
                    scheduledFlush?.cancelAndJoin()
                    if (testRequests.bulk?.id != request.id) return@launch
                    flushPendingTestResults(request)
                    onTestsFinished(request.id)
                }
            }

            is MainServiceEvent.MeasureDelayCancelled -> {
                //if (testRequests.completeCurrent(event.requestId)) resetTestStatus()
            }

            is MainServiceEvent.MeasureConfigCancelled -> {
                if (testRequests.completeBulk(event.requestId) != null) {
                    cancelPendingTestResults()
                    resetTestStatus()
                }
            }

            MainServiceEvent.SubUpdateFinish -> {
                setupGroupTab(forceRefresh = true)
            }
        }
    }

    private fun queueTestResult(result: RealPingResult, request: MainTestRequests.Bulk) {
        pendingTestResults[result.guid] = result.delayMillis
        if (testResultFlushJob?.isActive == true) return

        testResultFlushJob = viewModelScope.launch {
            while (pendingTestResults.isNotEmpty()) {
                delay(TEST_RESULT_FLUSH_INTERVAL_MS)
                flushPendingTestResults(request)
            }
        }
    }

    private suspend fun flushPendingTestResults(request: MainTestRequests.Bulk) {
        if (pendingTestResults.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return

        val updates = cacheMutex.withLock {
            val drained = pendingTestResults.toMap()
            pendingTestResults.clear()
            groupDataCache[request.groupId]?.let { cached ->
                groupDataCache[request.groupId] = applyTestDelayResults(cached, drained)
            }
            drained
        }
        if (updates.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return
        mutableServerGroupState(request.groupId).update { current ->
            current.copy(
                servers = applyTestDelayResults(current.servers, updates),
                rows = applyTestDelayResultsToRows(current.rows, updates),
            )
        }
    }

    internal fun formatStatus(status: MainStatus): String = when (status) {
        MainStatus.Disconnected -> getString(R.string.connection_not_connected)
        MainStatus.Connected -> getString(R.string.connection_connected)
        MainStatus.Testing -> getString(R.string.connection_test_testing)
        is MainStatus.TestProgress -> getString(
            R.string.connection_running_task_left,
            status.progress
        )
        is MainStatus.AutoConnect -> status.message

        is MainStatus.ConnectionTest -> formatConnectionTestResult(status.result)
    }

    private fun formatConnectionTestResult(result: ConnectionTestResult): String {
        val status = if (result.delayMillis >= 0) {
            val delay = getString(R.string.server_test_delay_value, result.delayMillis)
            getString(R.string.connection_test_available, delay)
        } else {
            val detail = result.errorMessage.ifBlank {
                getString(R.string.connection_test_empty_message)
            }
            getString(R.string.connection_test_error, detail)
        }

        if (result.delayMillis < 0 || (result.country == null && result.ipAddress == null)) {
            return status
        }

        val unknown = getString(R.string.value_unknown)
        return "$status\n(${result.country ?: unknown}) ${result.ipAddress ?: unknown}"
    }

    // ---------- Public state accessors ----------
    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupServerFlows.computeIfAbsent(groupId) {
            val groupState = mutableServerGroupState(groupId)
            groupState
                .map { it.servers }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                    initialValue = groupState.value.servers,
                )
        }

    internal fun serverGroupState(groupId: String): StateFlow<ServerGroupUiState> =
        mutableServerGroupState(groupId).asStateFlow()

    private fun mutableServerGroupState(groupId: String): MutableStateFlow<ServerGroupUiState> =
        groupUiFlows.computeIfAbsent(groupId) { MutableStateFlow(ServerGroupUiState()) }

    private fun currentServers(): List<ServersCache> =
        mutableServerGroupState(uiState.value.selectedGroupId).value.servers

    // ---------- Action handler ----------
    fun onAction(action: MainAction) {
        when (action) {
            MainAction.Initialize -> initialize()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.AutoConnectBestServer -> startAutoConnectBestServer()
            MainAction.RemoveAllServers -> removeAllServerAsync()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            MainAction.UpdateSubscriptions -> updateSubscriptionsOnly(uiState.value.selectedGroupId.ifEmpty { null })
            MainAction.ExportAll -> exportAllAsync()
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ImportBatchConfig -> importBatchConfig(action.configText)
            is MainAction.ImportAristaConfigs -> importAristaConfigs(action.configText)
            MainAction.ImportClipboard -> importClipboardAsync()
            is MainAction.ShareClipboard -> {
                AngConfigManager.share2Clipboard(app, action.guid)
            }

            is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
            is MainAction.LocateHandled -> consumeLocateTarget(action.target)
            is MainAction.MoveServer -> moveServer(action)
            is MainAction.ShareQRCode -> {
                val bitmap = share2QRCode(action.guid)
                _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
            }

            MainAction.DismissQRCodeDialog -> {
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.Exit,
            MainAction.ToggleService,
            MainAction.TestCurrentServer,
            MainAction.ImportQRcode,
            MainAction.ImportConfigLocal,
            is MainAction.ImportManually,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    fun initialize() {
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32)
                initAssets()
                syncSubscriptions()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    fun refreshUiSettings() {
        _uiState.update {
            it.copy(
                confirmRemove = getConfirmRemove(),
                doubleColumnDisplay = getDoubleColumnDisplay()
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(guids: List<String>): List<ServersCache> =
        guids.mapNotNull { guid ->
            currentCoroutineContext().ensureActive()
            val profile = decodeServerConfig(guid) ?: return@mapNotNull null
            val affiliation = decodeAffiliationInfo(guid)
            ServersCache(
                guid = guid,
                profile = profile.copy(),
                testDelayMillis = affiliation?.testDelayMillis ?: 0L
            )
        }

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false
    ): List<ServersCache> {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock {
            if (!forceRefresh) {
                cacheMutex.withLock { groupDataCache[groupId]?.let { return@withLock it } }
            }
            val servers = buildServersCache(getServerGuidList(groupId))
            currentCoroutineContext().ensureActive()
            cacheMutex.withLock { groupDataCache[groupId] = servers }
            servers
        }
    }

    private fun applyKeywordFilter(servers: List<ServersCache>, keyword: String): List<ServersCache> {
        if (keyword.isEmpty()) return servers
        val regex = try {
            Regex(keyword, RegexOption.IGNORE_CASE)
        } catch (_: PatternSyntaxException) {
            return servers
        }
        return servers.filter { cache ->
            val profile = cache.profile
            profile.remarks.matchesPattern(regex, keyword) ||
                    profile.description.orEmpty().matchesPattern(regex, keyword) ||
                    profile.server.orEmpty().matchesPattern(regex, keyword) ||
                    profile.configType.name.matchesPattern(regex, keyword)
        }
    }

    private fun updateGroupUi(groupId: String, servers: List<ServersCache>) {
        val keyword = uiState.value.searchQuery.trim()
        val filteredServers = applyKeywordFilter(servers, keyword)
        mutableServerGroupState(groupId).value = ServerGroupUiState(
            servers = filteredServers,
            rows = buildServerRows(groupId, filteredServers),
            isFiltered = keyword.isNotEmpty()
        )
    }

    private fun buildServerRows(groupId: String, servers: List<ServersCache>): List<ServerRowUiModel> {
        val subscriptionRemarks = if (groupId.isEmpty()) {
            servers.asSequence()
                .map { it.profile.subscriptionId }
                .filter { it.isNotEmpty() }
                .distinct()
                .associateWith { subscriptionId ->
                    decodeSubscription(subscriptionId)?.remarks.orEmpty()
                }
        } else {
            emptyMap()
        }
        return servers.map { server ->
            buildServerRowUiModel(
                server = server,
                subscriptionRemarks = subscriptionRemarks[server.profile.subscriptionId].orEmpty()
            )
        }
    }

    private fun resolveSelectedGroup(groups: List<GroupMapItem>): String {
        val current = uiState.value.selectedGroupId
        val resolved = when {
            groups.isEmpty() -> ""
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }
        if (resolved != current) {
            setSelectedSubscriptionId(resolved)
        }
        return resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()

        return viewModelScope.launch(ioDispatcher) {
            try {
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                val groups = getSubscriptions().map {
                    GroupMapItem(
                        id = it.guid,
                        remarks = it.subscription.remarks,
                    )
                }
                val selectedGroup = resolveSelectedGroup(groups)
                val validIds = groups.mapTo(HashSet()) { it.id }
                groupUiFlows.keys.removeAll { it !in validIds }
                groupServerFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                _uiState.update {
                    it.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = getSelectServer(),
                    )
                }
                groups.forEach { mutableServerGroupState(it.id) }

                if (groups.isEmpty()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                    return@launch
                }

                val selectedServers = loadGroup(selectedGroup, forceRefresh)
                updateGroupUi(selectedGroup, selectedServers)

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32)
                        val servers = loadGroup(groupId, forceRefresh)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    private fun importClipboardAsync() {
        try {
            val text = Utils.getClipboard(app)
            importBatchConfig(text)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
            toastError(R.string.toast_failure)
        }
    }

    private fun shareFullContentAsync(guid: String) {
        launchLoading {
            val result = withContext(ioDispatcher) {
                AngConfigManager.shareFullContent2Clipboard(app, guid)
            }
            if (result == 0) toastSuccess(R.string.toast_success)
            else toastError(R.string.toast_failure)
        }
    }

    private fun importBatchConfig(configText: String) {
        _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_preparing_configs))) }
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val (count, countSub) = importBatchConfigFromText(
                        configText, uiState.value.selectedGroupId, true
                    )
                    when {
                        count > 0 -> {
                            toast(getString(R.string.title_import_config_count, count))
                            setupGroupTab(forceRefresh = true)
                        }

                        countSub > 0 -> setupGroupTab(forceRefresh = true)
                        else -> toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun updateSubscriptionsOnly(subId: String? = null) {
        SubscriptionUpdateViewModel(app).updateSubscriptionsOnly(
            subId = subId,
            onLoadingStateChanged = { loading -> setLoading(loading) },
            onUpdated = {
                onAction(MainAction.RefreshGroups)
                refreshSelectedGuid()
            }
        )
    }

    private fun exportAllAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val groupId = uiState.value.selectedGroupId
                    val list = if (groupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                        getServerGuidList("")
                    } else {
                        currentServers().map { it.guid }
                    }
                    val ret = shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeAllServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count =
                        if (uiState.value.selectedGroupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                            removeAllServer()
                        } else {
                            val guids = currentServers().map { it.guid }
                            guids.forEach { removeServer(it) }
                            guids.size
                        }
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                    }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete all failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeDuplicateServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val seen = HashSet<ProfileItem>()
                    val duplicates = ArrayList<String>()
                    currentServers().forEach { server ->
                        val profile = server.profile
                        if (!profile.configType.isComplexType()) {
                            val identity = profile.duplicateIdentity()
                            if (!seen.add(identity)) duplicates += server.guid
                        }
                    }
                    duplicates.forEach { removeServer(it) }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_duplicate_config_count, duplicates.size))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count = removeInvalidServerInternal()
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                        setupGroupTab(forceRefresh = true)
                    }
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerInternal(): Int {
        val visibleServersOnly =
            uiState.value.selectedGroupId.isNotEmpty() || uiState.value.searchQuery.isNotBlank()
        return if (visibleServersOnly) {
            currentServers().sumOf { server ->
                removeInvalidServer(server.guid)
            }
        } else {
            removeInvalidServersInGroup("")
        }
    }

    private fun sortByTestResultsAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortByTestResultsInternal()
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true).join()
                    val selectedGroup = uiState.value.selectedGroupId
                    val firstServer = loadGroup(selectedGroup).firstOrNull()?.guid
                    if (firstServer != null) {
                        val target = LocateTarget(selectedGroup, firstServer)
                        _uiState.update { it.copy(locateTarget = target) }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort by test results failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortByTestResultsInternal() {
        val subs = if (uiState.value.selectedGroupId.isEmpty()) {
            getSubsList()
        } else {
            listOf(uiState.value.selectedGroupId)
        }
        subs.forEach { sortByTestResultsForSub(it) }
    }

    fun subscriptionIdChanged(id: String) {
        if (_uiState.value.groups.none { it.id == id }) return
        mutableServerGroupState(id)
        if (uiState.value.selectedGroupId != id) {
            setSelectedSubscriptionId(id)
            _uiState.update { it.copy(selectedGroupId = id) }
        }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == uiState.value.searchQuery) return
        savedStateHandle[SEARCH_QUERY_KEY] = keyword
        _uiState.update { it.copy(searchQuery = keyword) }
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            delay(300)
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            ensureActive()
            snapshot.forEach { (groupId, servers) ->
                ensureActive()
                updateGroupUi(groupId, servers)
            }
        }
    }

    fun updateSelectedGuid(guid: String) {
        setSelectServer(guid)
        _uiState.update { it.copy(selectedGuid = guid) }
    }

    fun refreshSelectedGuid() {
        _uiState.update { it.copy(selectedGuid = getSelectServer()) }
    }

    fun removeServerAndRefresh(guid: String) {
        if (guid == uiState.value.selectedGuid) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            removeServer(guid)
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    private fun moveServer(action: MainAction.MoveServer) {
        val groupId = action.groupId
        val groupFlow = groupUiFlows[groupId] ?: return
        val current = groupFlow.value
        if (!current.canReorder(groupId, uiState.value.searchQuery)) return
        groupFlow.value = current.moveServer(action.fromGuid, action.toGuid) ?: return
        // Keep immediate D-pad feedback, but apply queued moves by GUID to the stored index.
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        serverOrderPersistenceJobs[groupId] = viewModelScope.launch {
            previousPersistenceJob?.join()
            val saved = withContext(ioDispatcher) {
                try {
                    val order = moveServerInGroup(groupId, action.fromGuid, action.toGuid)
                    cacheMutex.withLock {
                        val cached = groupDataCache.remove(groupId)?.associateBy { it.guid }
                        if (order != null && cached != null && order.size == cached.size && order.all(cached::containsKey)) {
                            groupDataCache[groupId] = order.map(cached::getValue)
                        }
                    }
                    order != null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to save profile order for group: $groupId", error)
                    false
                }
            }
            if (serverOrderPersistenceJobs[groupId] == coroutineContext[Job]) {
                serverOrderPersistenceJobs.remove(groupId)
                if (!saved) setupGroupTab(forceRefresh = true)
            }
        }
    }

    // ---------- Testing ----------
    fun cancelAllPing() {
        bulkTestJob?.cancel()
        bulkTestJob = null
        testRequests.cancelBulk()
        testRequests.invalidateCurrent()
        cancelPendingTestResults()
        resetTestStatus()
        cancelAllPingService()
    }

    private fun resetTestStatus() {
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                status = if (testRequests.isTesting) MainStatus.Testing
                else if (it.isRunning) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    fun startAutoConnectBestServer() {
        if (uiState.value.isRunning || autoConnectActive) return
        if (currentServers().isEmpty()) {
            toastError(R.string.toast_failure)
            return
        }

        cancelAllPing()
        autoConnectActive = true
        autoConnectRetryPending = false
        autoConnectRetryJob?.cancel()
        autoConnectRetryJob = null
        autoConnectCandidates = emptyList()
        autoConnectIndex = 0

        viewModelScope.launch(ioDispatcher) {
            _uiState.update {
                it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_preparing_configs)))
            }
            try {
                val hasSubscriptions = MmkvManager.decodeSubscriptions().any {
                    it.subscription.enabled && it.subscription.url.isNotBlank()
                }
                if (hasSubscriptions) {
                    _uiState.update {
                        it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_updating_subscriptions)))
                    }
                    val updateResult = AngConfigManager.updateConfigViaSubAll()
                    if (updateResult.configCount > 0) {
                        setupGroupTab(forceRefresh = true).join()
                        val groupId = uiState.value.selectedGroupId
                        val refreshedServers = loadGroup(groupId, forceRefresh = true)
                        updateGroupUi(groupId, refreshedServers)
                    }
                }
                if (!autoConnectActive) return@launch
                testAllRealPing()
            } catch (cancelled: CancellationException) {
                cancelAutoConnect()
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Automatic best-server selection failed", error)
                cancelAutoConnect()
                toastError(R.string.toast_failure)
            }
        }
    }

    fun testAllRealPing(onlyTcp: Boolean = false) {
        cancelAllPing()
        val groupId = uiState.value.selectedGroupId
        val servers = currentServers()
        if (servers.isEmpty()) {
            return
        }
        val serverGuids = servers.map { it.guid }
        mutableServerGroupState(groupId).update { current ->
            current.copy(
                servers = current.servers.map { server ->
                    if (server.testDelayMillis == 0L) server
                    else server.copy(testDelayMillis = 0L)
                },
                rows = current.rows.map { row ->
                    if (row.testDelayMillis == 0L) row
                    else row.copy(testDelayMillis = 0L)
                }
            )
        }
        val request = testRequests.beginBulk(groupId)
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            subscriptionId = groupId,
            serverGuids = if (uiState.value.searchQuery.isNotEmpty()) serverGuids else emptyList(),
            onlyTcp = onlyTcp
        )
        _uiState.update {
            it.copy(
                isTesting = true,
                status = if (autoConnectActive) MainStatus.AutoConnect(getString(R.string.arista_status_testing_servers)) else MainStatus.Testing
            )
        }
        bulkTestJob = viewModelScope.launch {
            withContext(ioDispatcher) {
                clearAllTestDelayResults(serverGuids)
                val resetGuids = serverGuids.toHashSet()
                cacheMutex.withLock {
                    groupDataCache[groupId]?.let { cached ->
                        groupDataCache[groupId] = cached.map { server ->
                            if (server.guid !in resetGuids || server.testDelayMillis == 0L) server
                            else server.copy(testDelayMillis = 0L)
                        }
                    }
                }
            }
            sendMsg2TestService(message, request.id)
        }
    }

    private fun cancelPendingTestResults() {
        testResultFlushJob?.cancel()
        testResultFlushJob = null
        pendingTestResults.clear()
    }

    fun testCurrentServerRealPing() {
        if (!uiState.value.isRunning) return
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        testCurrentServerRealPingService("")
    }

    private fun onTestsFinished(requestId: String) {
        if (testRequests.completeBulk(requestId) == null) return
        resetTestStatus()
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
            val groupId = uiState.value.selectedGroupId
            loadGroup(groupId, forceRefresh = true)
            if (!autoConnectActive) return@launch
            _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_sorting_servers))) }
            sortByTestResultsForSub(groupId)
            cacheMutex.withLock { groupDataCache.remove(groupId) }
            val sortedServers = loadGroup(groupId, forceRefresh = true)
            updateGroupUi(groupId, sortedServers)
            autoConnectCandidates = sortedServers
                .filter { it.testDelayMillis > 0L }
                .sortedBy { it.testDelayMillis }
                .map { it.guid }
                .distinct()
            autoConnectIndex = 0
            if (autoConnectCandidates.isEmpty()) {
                autoConnectActive = false
                toastError(R.string.toast_failure)
                return@launch
            }
            _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_connecting_best))) }
            startNextAutoConnectCandidate()
        }
    }

    private fun startNextAutoConnectCandidate() {
        if (!autoConnectActive) return
        if (autoConnectIndex >= autoConnectCandidates.size) {
            autoConnectActive = false
            autoConnectCandidates = emptyList()
            autoConnectIndex = 0
            toastError(R.string.toast_services_failure)
            return
        }
        val attempt = autoConnectIndex + 1
        val total = autoConnectCandidates.size
        val guid = autoConnectCandidates[autoConnectIndex++]
        _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_connecting_attempt, attempt, total))) }
        updateSelectedGuid(guid)
        autoConnectRequestsChannel.trySend(guid)
    }

    fun cancelAutoConnect() {
        autoConnectActive = false
        autoConnectRetryPending = false
        autoConnectRetryJob?.cancel()
        autoConnectRetryJob = null
        autoConnectCandidates = emptyList()
        autoConnectIndex = 0
    }

    fun onAutoConnectPermissionDenied() = cancelAutoConnect()

    private fun importAristaConfigs(configText: String) {
        if (autoConnectActive) return
        autoConnectActive = true
        autoConnectRetryPending = false
        autoConnectRetryJob?.cancel()
        autoConnectRetryJob = null
        autoConnectCandidates = emptyList()
        autoConnectIndex = 0
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val (count, countSub) = importBatchConfigFromText(
                        configText, uiState.value.selectedGroupId, true
                    )
                    if (count <= 0 && countSub <= 0) {
                        autoConnectActive = false
                        toastError(R.string.toast_failure)
                        return@withContext
                    }
                    setupGroupTab(forceRefresh = true).join()
                    val groupId = uiState.value.selectedGroupId
                    val servers = loadGroup(groupId, forceRefresh = true)
                    updateGroupUi(groupId, servers)
                    if (servers.isEmpty()) {
                        autoConnectActive = false
                        toastError(R.string.toast_failure)
                        return@withContext
                    }
                    AristaConfigRepository.markInitialImportComplete(app)
                    _uiState.update { it.copy(status = MainStatus.AutoConnect(getString(R.string.arista_status_testing_connection))) }
                    testAllRealPing()
                } catch (cancelled: CancellationException) {
                    autoConnectActive = false
                    throw cancelled
                } catch (error: Exception) {
                    autoConnectActive = false
                    LogUtil.e(AppConfig.TAG, "Arista import workflow failed", error)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun triggerLocateSelectedServer() {
        viewModelScope.launch(ioDispatcher) {
            val selected = getSelectServer() ?: return@launch
            val profile = decodeServerConfig(selected) ?: return@launch
            val groupId = locateProfileGroupId(profile.subscriptionId, uiState.value.groups) ?: return@launch
            updateGroupUi(groupId, loadGroup(groupId))
            if (_uiState.value.selectedGroupId != groupId) {
                setSelectedSubscriptionId(groupId)
            }
            val target = LocateTarget(groupId, selected)
            _uiState.update {
                it.copy(selectedGroupId = groupId, locateTarget = target)
            }
        }
    }

    private fun consumeLocateTarget(target: LocateTarget) {
        _uiState.update { state ->
            if (state.locateTarget == target) state.copy(locateTarget = null) else state
        }
    }

    // ---------- Running state ----------
    private fun updateRunningState(running: Boolean, clearTestingText: Boolean = true) {
        if (!running || clearTestingText) testRequests.invalidateCurrent()
        _uiState.update { state ->
            state.copy(
                isRunning = running,
                isTesting = testRequests.isTesting,
                status = if (!clearTestingText && state.isRunning == running) state.status
                else if (running) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        cancelAllPing()
        unregisterServiceReceiver()
        super.onCleared()
    }

    // ---------- Encapsulated Storage Helpers ----------
    private fun getSelectedSubscriptionId(): String =
        MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()

    private fun setSelectedSubscriptionId(id: String) {
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, id)
    }

    private fun getSelectServer(): String? =
        MmkvManager.getSelectServer()

    private fun setSelectServer(guid: String) {
        MmkvManager.setSelectServer(guid)
    }

    private fun getConfirmRemove(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    private fun getDoubleColumnDisplay(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false)

    private fun decodeServerConfig(guid: String): ProfileItem? =
        MmkvManager.decodeServerConfig(guid)

    private fun decodeAffiliationInfo(guid: String): ServerAffiliationInfo? =
        MmkvManager.decodeServerAffiliationInfo(guid)

    private fun decodeSubscription(id: String) =
        MmkvManager.decodeSubscription(id)

    private fun removeServer(guid: String) =
        MmkvManager.removeServer(guid)

    private fun removeAllServer(): Int =
        MmkvManager.removeAllServer()

    private fun removeInvalidServer(guid: String): Int =
        MmkvManager.removeInvalidServer(guid)

    private fun moveServerInGroup(groupId: String, fromGuid: String, toGuid: String) =
        MmkvManager.moveServerInGroup(groupId, fromGuid, toGuid)

    private fun clearAllTestDelayResults(guids: List<String>) =
        MmkvManager.clearAllTestDelayResults(guids)

    private fun getSubsList(): List<String> =
        MmkvManager.decodeSubsList()

    private fun initAssets() {
        SettingsManager.initAssets(app, app.assets)
    }

    private fun syncSubscriptions() {
        SubscriptionUpdater.sync(app)
    }

    private fun getSubscriptions(): List<SubscriptionCache> {
        val result = mutableListOf<SubscriptionCache>()
        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_GROUP_ALL_DISPLAY)) {
            result += SubscriptionCache(
                guid = "",
                subscription = SubscriptionItem().apply {
                    remarks = getString(R.string.filter_config_all)
                }
            )
        }
        result += MmkvManager.decodeSubscriptions()
        return result
    }

    private fun getServerGuidList(groupId: String): List<String> =
        if (groupId.isEmpty()) {
            MmkvManager.decodeAllServerList()
        } else {
            MmkvManager.decodeServerList(groupId)
        }

    private fun removeInvalidServersInGroup(groupId: String): Int =
        if (groupId.isEmpty()) {
            MmkvManager.removeInvalidServer("")
        } else {
            getServerGuidList(groupId).sumOf { MmkvManager.removeInvalidServer(it) }
        }

    private fun sortByTestResultsForSub(subId: String) {
        AngConfigManager.sortByTestResultsForSub(subId)
    }

    private fun importBatchConfigFromText(
        server: String?,
        subscriptionId: String,
        updateUI: Boolean
    ): Pair<Int, Int> = AngConfigManager.importBatchConfig(server, subscriptionId, updateUI)


    private fun shareNonCustomConfigsToClipboard(guids: List<String>): Int =
        AngConfigManager.shareNonCustomConfigsToClipboard(app, guids)

    private fun share2QRCode(guid: String): Bitmap? =
        AngConfigManager.share2QRCode(guid)

    private fun sendMsg2TestService(msg: TestServiceMessage, requestId: String? = null) {
        MessageHelper.sendMsg2TestService(app, msg, requestId)
    }

    private fun cancelAllPingService() {
        sendMsg2TestService(
            TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_CANCEL)
        )
    }

    private fun testCurrentServerRealPingService(requestId: String) {
        MessageHelper.sendMsg2ServiceForResult(app, AppConfig.MSG_MEASURE_DELAY, requestId) { handled ->
            if (!handled) {
                viewModelScope.launch {
                    _uiState.update { it.copy(isTesting = false) }
                }
            }
        }
    }

    // ---------- Factory ----------
    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, extras.createSavedStateHandle()) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    private companion object {
        const val SEARCH_QUERY_KEY = "main_search_query"
        const val TEST_RESULT_FLUSH_INTERVAL_MS = 500L
    }
}
