package com.v2ray.ang.vm

import android.app.Application
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.AppSelection
import com.v2ray.ang.util.AppManagerUtil
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.text.Collator

/**
 * ViewModel for PerAppProxy screen.
 * Holds all UI state and business logic.
 */
class PerAppProxyViewModel(application: Application) : BaseViewModel(application) {

    // Blacklist (apps to be proxied or bypassed)
    private val _blacklist = MutableStateFlow(loadBlacklist())
    val blacklist: StateFlow<Set<String>> = _blacklist.asStateFlow()

    // UI states
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _displayedApps = MutableStateFlow<List<AppInfo>>(emptyList())
    val displayedApps: StateFlow<List<AppInfo>> = _displayedApps.asStateFlow()

    private val _perAppProxyEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)
    )
    val perAppProxyEnabled: StateFlow<Boolean> = _perAppProxyEnabled.asStateFlow()

    private val _bypassApps = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)
    )
    val bypassApps: StateFlow<Boolean> = _bypassApps.asStateFlow()

    private val _recentFirst = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_RECENT_FIRST, false)
    )
    val recentFirst = _recentFirst.asStateFlow()

    fun setRecentFirst(enabled: Boolean) {
        if (!MmkvManager.encodeSettings(AppConfig.PREF_PER_APP_RECENT_FIRST, enabled)) {
            LogUtil.e(AppConfig.TAG, "Failed to save per-app sort order")
            toastError(R.string.toast_failure)
            return
        }
        _recentFirst.value = enabled
        loadApps(refresh = true)
    }

    // Cached full list for filtering
    private var appsAll: List<AppInfo>? = null
    private var currentQuery = ""
    private var isAppListLoading = false

    // Blacklist operations
    fun toggle(packageName: String) {
        val currentSelection = _blacklist.value
        val newSelection = if (packageName in currentSelection) {
            currentSelection - packageName
        } else {
            currentSelection + packageName
        }
        replaceBlacklist(newSelection)
        SettingsChangeManager.makeRestartService()
    }

    private fun loadBlacklist(): Set<String> {
        return MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.toSet() ?: emptySet()
    }

    private fun replaceBlacklist(newBlacklist: Set<String>) {
        if (newBlacklist == _blacklist.value) return

        _blacklist.value = newBlacklist
        MmkvManager.encodeSettings(AppConfig.PREF_PER_APP_PROXY_SET, newBlacklist.toMutableSet())
    }

    fun setPerAppProxyEnabled(enabled: Boolean) {
        saveRoutingSwitch(AppConfig.PREF_PER_APP_PROXY, _perAppProxyEnabled, enabled)
    }

    fun setBypassAppsEnabled(enabled: Boolean) {
        saveRoutingSwitch(AppConfig.PREF_BYPASS_APPS, _bypassApps, enabled)
    }

    private fun saveRoutingSwitch(key: String, state: MutableStateFlow<Boolean>, enabled: Boolean) {
        if (state.value == enabled) return
        if (!MmkvManager.encodeSettings(key, enabled)) {
            LogUtil.e(AppConfig.TAG, "Failed to save per-app routing setting: $key")
            toastError(R.string.toast_failure)
            return
        }
        state.value = enabled
        SettingsChangeManager.makeRestartService()
    }

    // Load and filter apps
    fun loadApps(refresh: Boolean = false) {
        if ((!refresh && appsAll != null) || isAppListLoading) return

        isAppListLoading = true
        launchLoading {
            try {
                val apps = AppManagerUtil.loadNetworkAppList(app)
                // The menu can change the order while packages are loading.
                var sorted: List<AppInfo>
                do {
                    val recent = _recentFirst.value
                    sorted = withContext(Dispatchers.Default) {
                        sortPerAppList(apps, _blacklist.value, recent)
                    }
                } while (recent != _recentFirst.value)
                appsAll = sorted
                _displayedApps.value = applyFilter(currentQuery)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.ANG_PACKAGE, "Error loading apps", e)
            } finally {
                isAppListLoading = false
            }
        }
    }

    fun filterApps(query: String) {
        _searchQuery.value = query
        currentQuery = query
        _displayedApps.value = applyFilter(query)
    }

    private fun applyFilter(query: String): List<AppInfo> {
        val apps = appsAll ?: return emptyList()
        if (query.isEmpty()) return apps

        return apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
        }
    }

    // Bulk actions
    fun selectAll() {
        val displayedApps = _displayedApps.value
        if (displayedApps.isEmpty()) return
        val currentSelection = _blacklist.value
        val allSelected = displayedApps.all { it.packageName in currentSelection }
        val newSelection = currentSelection.toMutableSet().apply {
            displayedApps.forEach { app ->
                if (allSelected) remove(app.packageName) else add(app.packageName)
            }
        }
        replaceBlacklist(newSelection)
        enablePerAppProxyAndRestart()
    }

    fun invertSelection() {
        val displayedApps = _displayedApps.value
        if (displayedApps.isEmpty()) return
        replaceBlacklist(AppSelection.invert(_blacklist.value, displayedApps.map { it.packageName }))
        enablePerAppProxyAndRestart()
    }

    fun selectProxyAppAuto() {
        launchLoading {
            val url = AppConfig.ANDROID_PACKAGE_NAME_LIST_URL
            var content = withContext(Dispatchers.IO) {
                HttpUtil.getUrlContent(
                    UrlContentRequest(
                        url = url,
                        timeout = 5000
                    )
                )
            }
            if (content.isNullOrEmpty()) {
                val proxyUsername = SettingsManager.getSocksUsername()
                val proxyPassword = SettingsManager.getSocksPassword()
                val httpPort = SettingsManager.getHttpPort()
                content = withContext(Dispatchers.IO) {
                    HttpUtil.getUrlContent(
                        UrlContentRequest(
                            url = url,
                            timeout = 5000,
                            httpPort = httpPort,
                            proxyUsername = proxyUsername,
                            proxyPassword = proxyPassword
                        )
                    )
                } ?: ""
            }
            val success = applyProxyAppList(
                content = content,
                forceGoogleApps = true
            )
            if (success) {
                enablePerAppProxyAndRestart()
            }
        }
    }

    fun importProxyApp() {
        val content = Utils.getClipboard(app)
        if (content.isNullOrEmpty()) return

        launchLoading {
            val success = applyProxyAppList(
                content = content,
                forceGoogleApps = false
            )
            if (success) {
                enablePerAppProxyAndRestart()
            }
        }
    }

    fun exportProxyApp() {
        val export = buildString {
            append(_bypassApps.value)
            _blacklist.value.forEach { packageName ->
                append(System.lineSeparator())
                append(packageName)
            }
        }
        Utils.setClipboard(app, export)
        toastSuccess(R.string.toast_success)
    }

    private suspend fun applyProxyAppList(content: String, forceGoogleApps: Boolean): Boolean {
        val installedApps = appsAll ?: return false

        try {
            val proxyAppList = if (content.isEmpty()) {
                withContext(Dispatchers.IO) {
                    Utils.readTextFromAssets(app, "proxy_package_name")
                }
            } else content
            if (proxyAppList.isNullOrEmpty()) return false

            val bypassApps = _bypassApps.value
            val newBlacklist = withContext(Dispatchers.Default) {
                AppSelection.fromProxyList(
                    packageNames = installedApps.map { it.packageName },
                    proxyAppList = proxyAppList,
                    bypassApps = bypassApps,
                    forceGoogleApps = forceGoogleApps
                )
            }
            replaceBlacklist(newBlacklist)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Error selecting proxy app", e)
            return false
        }
        return true
    }

    private fun enablePerAppProxyAndRestart() {
        if (_perAppProxyEnabled.value) {
            SettingsChangeManager.makeRestartService()
        } else {
            setPerAppProxyEnabled(true)
        }
    }
}

internal fun sortPerAppList(apps: List<AppInfo>, selectedPackages: Set<String>, recentFirst: Boolean): List<AppInfo> {
    if (recentFirst) {
        return apps.sortedWith(compareByDescending<AppInfo> { it.firstInstallTime.coerceAtLeast(0L) }
            .thenBy { it.packageName })
    }

    val collator = Collator.getInstance()
    return apps.sortedWith { p1, p2 ->
        val s1 = p1.packageName in selectedPackages
        val s2 = p2.packageName in selectedPackages
        when {
            s1 && !s2 -> -1
            !s1 && s2 -> 1
            p1.isSystemApp && !p2.isSystemApp -> 1
            !p1.isSystemApp && p2.isSystemApp -> -1
            else -> collator.compare(p1.appName, p2.appName)
        }
    }
}
