package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.handler.NotificationManager as ServiceNotificationManager
import com.v2ray.ang.handler.AristaConfigRepository
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.SubscriptionUpdateDialog
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import android.widget.Toast

@Composable
fun MainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val groups = uiState.groups
    val isLoading by mainViewModel.isLoading.collectAsStateWithLifecycle()
    val trafficSpeed by ServiceNotificationManager.trafficSpeed.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val displayText = mainViewModel.formatStatus(uiState.status)
    val selectedGuid = uiState.selectedGuid
    val doubleColumnDisplay = uiState.doubleColumnDisplay
    val confirmRemove = uiState.confirmRemove
    val shareQRCodeBitmap = uiState.shareQRCodeBitmap

    val isDarkTheme = LocalDarkTheme.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showSearch by rememberSaveable { mutableStateOf(false) }
    val searchQuery = uiState.searchQuery
    var showDelAllConfirm by remember { mutableStateOf(false) }
    var showDelDuplicateConfirm by remember { mutableStateOf(false) }
    var showDelInvalidConfirm by remember { mutableStateOf(false) }
    var showSubscriptionUpdateDialog by remember { mutableStateOf(false) }
    var isAristaDownloading by remember { mutableStateOf(false) }
    val aristaConnectScope = rememberCoroutineScope()
    val aristaConnectContext = LocalContext.current
    var showRemoveConfirm by rememberSaveable(stateSaver = ServerDeleteTarget.Saver) {
        mutableStateOf<ServerDeleteTarget?>(null)
    }

    var shareTarget by remember { mutableStateOf<Triple<String, ProfileItem, Boolean>?>(null) }
    val removeServer: (String, String) -> Unit = { guid, profileName ->
        if (confirmRemove) {
            showRemoveConfirm = ServerDeleteTarget(guid, profileName)
        } else {
            onAction(MainAction.RemoveServer(guid))
        }
    }

    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { groups.size.coerceAtLeast(1) }
    )

    LaunchedEffect(groups, uiState.selectedGroupId) {
        if (groups.isEmpty()) return@LaunchedEffect
        val selectedIndex = groups.indexOfFirst { it.id == uiState.selectedGroupId }
            .takeIf { it >= 0 } ?: 0
        if (!pagerState.isScrollInProgress && pagerState.settledPage != selectedIndex) {
            pagerState.scrollToPage(selectedIndex)
        }
    }

    val latestGroups by rememberUpdatedState(groups)
    // Height of the floating connection bar, so the server lists can scroll clear of it.
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val currentGroups = latestGroups
                if (page in currentGroups.indices) {
                    onAction(MainAction.SelectGroup(currentGroups[page].id))
                }
            }
    }

    MainDialogs(
        showDelAllConfirm = showDelAllConfirm,
        onDismissDelAll = { showDelAllConfirm = false },
        onConfirmDelAll = { showDelAllConfirm = false; onAction(MainAction.RemoveAllServers) },
        showDelDuplicateConfirm = showDelDuplicateConfirm,
        onDismissDelDuplicate = { showDelDuplicateConfirm = false },
        onConfirmDelDuplicate = { showDelDuplicateConfirm = false; onAction(MainAction.RemoveDuplicateServers) },
        showDelInvalidConfirm = showDelInvalidConfirm,
        onDismissDelInvalid = { showDelInvalidConfirm = false },
        onConfirmDelInvalid = { showDelInvalidConfirm = false; onAction(MainAction.RemoveInvalidServers) },
        showRemoveConfirm = showRemoveConfirm,
        onDismissRemove = { showRemoveConfirm = null },
        onConfirmRemove = { guid -> showRemoveConfirm = null; onAction(MainAction.RemoveServer(guid)) }
    )

    if (shareTarget != null) {
        val (guid, profile, more) = shareTarget!!
        ShareMethodDialog(
            guid = guid,
            profile = profile,
            more = more,
            onDismiss = { shareTarget = null },
            onAction = onAction,
            onRemove = removeServer,
        )
    }
    if (shareQRCodeBitmap != null) {
        QRCodeDialog(bitmap = shareQRCodeBitmap, onDismiss = { onAction(MainAction.DismissQRCodeDialog) })
    }
    if (showSubscriptionUpdateDialog) {
        SubscriptionUpdateDialog(
            onLoadingStateChanged = { loading -> mainViewModel.setLoading(loading) },
            onUpdated = {
                onAction(MainAction.RefreshGroups)
                mainViewModel.refreshSelectedGuid()
            },
            onDismiss = { showSubscriptionUpdateDialog = false }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            MainDrawerContent(
                drawerState = drawerState,
                onNavigate = { route ->
                    scope.launch { drawerState.close() }
                    onNavigate(route)
                }
            )
        }
    ) {
        Scaffold(
            contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
            topBar = {
                MainTopBar(
                    isLoading = isLoading,
                    showSearch = showSearch,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { onAction(MainAction.Search(it)) },
                    onSearchClose = {
                        onAction(MainAction.Search(""))
                        showSearch = false
                    },
                    onSearchToggle = { show: Boolean -> showSearch = show },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onMoreMenuAction = { action ->
                        when (action) {
                            MainMoreMenuAction.RestartService -> onAction(MainAction.RestartService)
                            MainMoreMenuAction.DeleteAll -> showDelAllConfirm = true
                            MainMoreMenuAction.DeleteDuplicate -> showDelDuplicateConfirm = true
                            MainMoreMenuAction.DeleteInvalid -> showDelInvalidConfirm = true
                            MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
                            MainMoreMenuAction.LocateSelected -> onAction(MainAction.LocateSelectedServer)
                            MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
                            MainMoreMenuAction.TestAll -> onAction(MainAction.TestAllServers)
                            MainMoreMenuAction.TestAllRealPing -> onAction(MainAction.TestRealAllServers)
                            MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
                            MainMoreMenuAction.UpdateSubscriptionsMore -> showSubscriptionUpdateDialog = true
                        }
                    }
                )
            },
            floatingActionButton = {},
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val bottomBarHeight = with(LocalDensity.current) { bottomBarHeightPx.toDp() }

            Box(Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            // No bottom padding: the lists run behind the floating connection bar.
                            .padding(
                                start = innerPadding.calculateStartPadding(layoutDirection),
                                top = innerPadding.calculateTopPadding(),
                                end = innerPadding.calculateEndPadding(layoutDirection)
                            )
                    ) {
                        AristaSourcePicker(
                            onImport = { configText -> onAction(MainAction.ImportAristaConfigs(configText)) },
                            onLoadingChanged = { isAristaDownloading = it },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (groups.size > 1) {
                            GroupTabBar(
                                groups = groups,
                                selectedTabIndex = pagerState.currentPage.coerceIn(0, groups.lastIndex),
                                mainViewModel = mainViewModel,
                                onTabClick = { targetIndex ->
                                    scope.launch {
                                        pagerState.navigateToPageOptimized(
                                            targetPage = targetIndex,
                                            animateAdjacentPage = true
                                        )
                                    }
                                }
                            )
                        }

                        if (groups.isNotEmpty()) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                userScrollEnabled = true,
                                beyondViewportPageCount = 1,
                                key = { page -> groups.getOrNull(page)?.id ?: "group-page-$page" }
                            ) { page ->
                                val group = groups.getOrNull(page) ?: return@HorizontalPager
    
                                GroupPagerPage(
                                    groupId = group.id,
                                    mainViewModel = mainViewModel,
                                    selectedGuid = selectedGuid,
                                    locateTarget = uiState.locateTarget,
                                    doubleColumnDisplay = doubleColumnDisplay,
                                    searchQuery = searchQuery,
                                    onSelectServer = { guid -> onAction(MainAction.SelectServer(guid)) },
                                    onEditServer = { guid, profile -> onAction(MainAction.EditServer(guid, profile)) },
                                    onShareServer = { guid, profile ->
                                        shareTarget = Triple(guid, profile, false)
                                    },
                                    onMoreServer = { guid, profile ->
                                        shareTarget = Triple(guid, profile, true)
                                    },
                                    onRemoveServer = removeServer,
                                    contentPadding = PaddingValues(
                                        start = 0.dp,
                                        top = 0.dp,
                                        end = 0.dp,
                                        bottom = bottomBarHeight + 8.dp
                                    )
                                )
                            }
                        } else {
                            androidx.compose.material3.Text(
                                text = stringResource(com.v2ray.ang.R.string.arista_empty_state),
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                MainBottomBar(
                    displayText = displayText,
                    speedText = stringResource(com.v2ray.ang.R.string.arista_live_speed, trafficSpeed.uploadBytesPerSecond.toSpeedString(), trafficSpeed.downloadBytesPerSecond.toSpeedString()),
                    isRunning = isRunning,
                    isLoading = isLoading || isAristaDownloading,
                    isDarkTheme = isDarkTheme,
                    onAction = onAction,
                    onConnect = {
                        if (isRunning) {
                            onAction(MainAction.ToggleService)
                        } else if (AristaConfigRepository.isInitialImportComplete(aristaConnectContext) &&
                            !selectedGuid.isNullOrBlank()
                        ) {
                            onAction(MainAction.ToggleService)
                        } else if (!isAristaDownloading) {
                            aristaConnectScope.launch {
                                isAristaDownloading = true
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        AristaConfigRepository.fetchAndCache(aristaConnectContext)
                                    }
                                    if (result.fromCache) {
                                        Toast.makeText(
                                            aristaConnectContext,
                                            aristaConnectContext.getString(com.v2ray.ang.R.string.arista_download_cached),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    onAction(MainAction.ImportAristaConfigs(result.configText))
                                } catch (error: Exception) {
                                    Toast.makeText(
                                        aristaConnectContext,
                                        error.message ?: aristaConnectContext.getString(com.v2ray.ang.R.string.arista_download_no_configs),
                                        Toast.LENGTH_LONG
                                    ).show()
                                } finally {
                                    isAristaDownloading = false
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { bottomBarHeightPx = it.height }
                )
            }
        }
    }
}


private enum class AristaSource(val label: String, val path: String) {
    Telegram("Telegram", "telegram"),
    GitHub("GitHub", "github")
}

private enum class AristaProtocol(val label: String, val path: String) {
    VLESS("VLESS", "vless"),
    VMess("VMess", "vmess"),
    Trojan("Trojan", "trojan"),
    Shadowsocks("Shadowsocks", "ss"),
    Hysteria2("Hysteria2", "hysteria2")
}

@Composable
private fun AristaSourcePicker(
    onImport: (String) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val savedSources = remember { AristaConfigRepository.selectedSources(context) }
    val savedProtocols = remember { AristaConfigRepository.selectedProtocols(context) }
    var telegram by rememberSaveable { mutableStateOf("telegram" in savedSources) }
    var github by rememberSaveable { mutableStateOf("github" in savedSources) }
    var selectedProtocols by rememberSaveable { mutableStateOf(savedProtocols.map { protocol ->
        when (protocol) {
            "vless" -> AristaProtocol.VLESS.name
            "vmess" -> AristaProtocol.VMess.name
            "trojan" -> AristaProtocol.Trojan.name
            "ss" -> AristaProtocol.Shadowsocks.name
            else -> AristaProtocol.Hysteria2.name
        }
    }.toSet()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    androidx.compose.material3.Surface(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
        color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(3.dp)) {
                androidx.compose.material3.Text(
                    text = stringResource(com.v2ray.ang.R.string.arista_home_title),
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                )
                androidx.compose.material3.Text(
                    text = stringResource(com.v2ray.ang.R.string.arista_home_subtitle),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            androidx.compose.foundation.layout.Row(
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = telegram,
                    onClick = { val next = !telegram; telegram = next; AristaConfigRepository.saveSelection(context, setOfNotNull(if (next) "telegram" else null, if (github) "github" else null), selectedProtocols.map { protocol -> when (protocol) { "VLESS" -> "vless"; "VMess" -> "vmess"; "Trojan" -> "trojan"; "Shadowsocks" -> "ss"; else -> "hysteria2" } }.toSet()) },
                    label = { androidx.compose.material3.Text(stringResource(com.v2ray.ang.R.string.arista_source_telegram)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = github,
                    onClick = { val next = !github; github = next; AristaConfigRepository.saveSelection(context, setOfNotNull(if (telegram) "telegram" else null, if (next) "github" else null), selectedProtocols.map { protocol -> when (protocol) { "VLESS" -> "vless"; "VMess" -> "vmess"; "Trojan" -> "trojan"; "Shadowsocks" -> "ss"; else -> "hysteria2" } }.toSet()) },
                    label = { androidx.compose.material3.Text(stringResource(com.v2ray.ang.R.string.arista_source_github)) }
                )
            }

            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)) {
                AristaProtocol.entries.chunked(3).forEach { rowProtocols ->
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(7.dp)
                    ) {
                        rowProtocols.forEach { protocol ->
                            val selected = protocol.name in selectedProtocols
                            androidx.compose.material3.FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedProtocols = if (selected) selectedProtocols - protocol.name
                                    else selectedProtocols + protocol.name
                                    AristaConfigRepository.saveSelection(
                                        context,
                                        buildSet {
                                            if (telegram) add("telegram")
                                            if (github) add("github")
                                        },
                                        selectedProtocols.map { item ->
                                            when (item) {
                                                "VLESS" -> "vless"
                                                "VMess" -> "vmess"
                                                "Trojan" -> "trojan"
                                                "Shadowsocks" -> "ss"
                                                else -> "hysteria2"
                                            }
                                        }.toSet()
                                    )
                                },
                                label = { androidx.compose.material3.Text(protocol.label) }
                            )
                        }
                    }
                }
            }

            androidx.compose.material3.Button(
                onClick = {
                    if (loading) return@Button
                    if (!telegram && !github) {
                        status = context.getString(com.v2ray.ang.R.string.arista_source_required)
                        return@Button
                    }
                    if (selectedProtocols.isEmpty()) {
                        status = context.getString(com.v2ray.ang.R.string.arista_protocol_required)
                        return@Button
                    }
                    val selectedSources = buildList {
                        if (telegram) add(AristaSource.Telegram)
                        if (github) add(AristaSource.GitHub)
                    }
                    val selectedProtocolItems = AristaProtocol.entries.filter { it.name in selectedProtocols }
                    loading = true
                    onLoadingChanged(true)
                    status = context.getString(com.v2ray.ang.R.string.arista_fetching_configs)
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val lines = linkedSetOf<String>()
                                val failedFiles = mutableListOf<String>()
                                var successfulFiles = 0
                                selectedSources.forEach { source ->
                                    selectedProtocolItems.forEach { protocol ->
                                        val url = "https://raw.githubusercontent.com/newtest2354-commits/AristaPanel/refs/heads/main/configs.txt/${source.path}/${protocol.path}/ALL.txt"
                                        val connection = URL(url).openConnection() as HttpURLConnection
                                        try {
                                            connection.requestMethod = "GET"
                                            connection.connectTimeout = 12000
                                            connection.readTimeout = 20000
                                            connection.setRequestProperty("User-Agent", "AristaVPN-Android")
                                            val responseCode = connection.responseCode
                                            if (responseCode !in 200..299) {
                                                throw IllegalStateException("HTTP $responseCode")
                                            }
                                            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                                            body.lineSequence().map(String::trim)
                                                .filter { it.isNotEmpty() && !it.startsWith("#") }
                                                .forEach(lines::add)
                                            successfulFiles++
                                        } catch (error: Exception) {
                                            failedFiles += "${source.label}/${protocol.label}: ${error.message.orEmpty()}"
                                        } finally {
                                            connection.disconnect()
                                        }
                                    }
                                }
                                if (lines.isEmpty()) {
                                    throw IllegalStateException(
                                        failedFiles.firstOrNull() ?: context.getString(com.v2ray.ang.R.string.arista_no_valid_configs)
                                    )
                                }
                                "OK|$successfulFiles|${failedFiles.size}|${lines.joinToString("\n")}"
                            }
                        }
                        result.onSuccess { payload ->
                            val parts = payload.split("|", limit = 4)
                            val count = parts.getOrNull(1).orEmpty()
                            val failedCount = parts.getOrNull(2)?.toIntOrNull() ?: 0
                            val text = parts.getOrNull(3).orEmpty()
                            if (text.isNotBlank()) {
                                AristaConfigRepository.cache(context, text)
                                AristaConfigRepository.saveSelection(
                                    context,
                                    buildSet {
                                        if (telegram) add("telegram")
                                        if (github) add("github")
                                    },
                                    selectedProtocolItems.map { it.path }.toSet()
                                )
                                onImport(text)
                                status = if (failedCount == 0) {
                                    context.getString(com.v2ray.ang.R.string.arista_fetch_success, count)
                                } else {
                                    context.getString(com.v2ray.ang.R.string.arista_fetch_partial, count, failedCount)
                                }
                            } else {
                                status = context.getString(com.v2ray.ang.R.string.arista_sources_empty)
                            }
                        }.onFailure { error ->
                            status = error.message ?: context.getString(com.v2ray.ang.R.string.arista_fetch_failed)
                        }
                        loading = false
                        onLoadingChanged(false)
                    }
                },
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
            ) {
                if (loading) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.size(9.dp))
                    androidx.compose.material3.Text(stringResource(com.v2ray.ang.R.string.arista_fetching))
                } else {
                    androidx.compose.material3.Text(stringResource(com.v2ray.ang.R.string.arista_fetch_and_add))
                }
            }

            if (status.isNotBlank()) {
                androidx.compose.material3.Text(
                    text = status,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
