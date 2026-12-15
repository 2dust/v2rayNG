package com.v2ray.ang.vm

import android.app.Application
import android.webkit.URLUtil
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.dto.entities.ensureUniqueIds
import com.v2ray.ang.enums.RoutingType
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class RoutingSettingsViewModel(application: Application) : BaseViewModel(application) {
    private companion object {
        // A newly opened list must read after edits accepted by the previous Activity.
        val ruleStorage = Mutex()
    }

    private val rulesets: MutableList<RulesetItem> = mutableListOf()

    private val _rulesetsFlow = MutableStateFlow<List<RulesetItem>>(emptyList())
    val rulesetsFlow: StateFlow<List<RulesetItem>> = _rulesetsFlow.asStateFlow()

    private val _domainStrategy = MutableStateFlow(loadDomainStrategy())
    val domainStrategy: StateFlow<String> = _domainStrategy.asStateFlow()

    private fun loadDomainStrategy(): String {
        val strategies = localizedContext.resources.getStringArray(R.array.routing_domain_strategy)
        return MmkvManager.decodeSettingsString(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY) ?: strategies.first()
    }

    fun setDomainStrategy(value: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_ROUTING_DOMAIN_STRATEGY, value)
        _domainStrategy.value = value
    }

    fun getAll(): List<RulesetItem> = rulesets.toList()

    fun reload() {
        replaceRules(readRules())
    }

    private fun readRules(): List<RulesetItem> {
        val loaded = MmkvManager.decodeRoutingRulesets() ?: mutableListOf()
        if (loaded.ensureUniqueIds()) MmkvManager.encodeRoutingRulesets(loaded)
        return loaded
    }

    private fun replaceRules(loaded: List<RulesetItem>) {
        rulesets.clear()
        rulesets.addAll(loaded)
        _rulesetsFlow.value = rulesets.toList()
    }

    internal fun reloadInBackground() {
        if (isLoading.value) return
        launchLoading {
            val loaded = ruleStorage.withLock { withContext(Dispatchers.IO) { readRules() } }
            replaceRules(loaded)
        }
    }

    internal suspend fun awaitRuleEdits() = ruleStorage.withLock { Unit }

    private fun editablePosition(id: String): Int =
        rulesets.editableRulePosition(id, isLoading.value)

    internal fun setRuleEnabled(id: String, enabled: Boolean) {
        val index = editablePosition(id)
        val rule = rulesets.getOrNull(index) ?: return
        if (rule.enabled == enabled) return
        rulesets[index] = rule.copy(enabled = enabled)
        publishRuleEdits()
    }

    internal fun removeRule(id: String) {
        val index = editablePosition(id)
        if (index < 0) return
        rulesets.removeAt(index)
        publishRuleEdits()
    }

    internal fun moveRule(id: String, offset: Int) {
        val from = editablePosition(id)
        if (rulesets.moveItem(from, from + offset)) publishRuleEdits()
    }

    private fun publishRuleEdits() {
        val snapshot = rulesets.toMutableList()
        _rulesetsFlow.value = snapshot
        // Queue in key-event order and finish an accepted write even if Back closes the list.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val saved = withContext(NonCancellable) {
                    ruleStorage.withLock { withContext(Dispatchers.IO) { MmkvManager.encodeRoutingRulesets(snapshot) } }
                }
                check(saved) { "Routing rule storage rejected the write" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to persist routing rule edits", e)
                toastError(R.string.toast_failure)
                if (_rulesetsFlow.value === snapshot) reloadInBackground()
            }
        }
    }

    fun update(position: Int, item: RulesetItem) {
        if (!isLoading.value && position in rulesets.indices) {
            rulesets[position] = item
            SettingsManager.saveRoutingRuleset(position, item)
            _rulesetsFlow.value = rulesets.toList()
        }
    }

    fun move(fromPosition: Int, toPosition: Int) {
        if (!isLoading.value && rulesets.moveItem(fromPosition, toPosition)) {
            MmkvManager.encodeRoutingRulesets(rulesets)
            _rulesetsFlow.value = rulesets.toList()
        }
    }

    fun importPredefined(type: RoutingType) {
        if (isLoading.value) return
        launchLoading {
            try {
                val saved = withContext(Dispatchers.IO) {
                    SettingsManager.resetRoutingRulesetsFromPresets(app, type)
                }
                finishImport(saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to import predefined ruleset", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun importFromClipboard() {
        val clipboard = try {
            Utils.getClipboard(app)
        } catch (e: Exception) {
            toastError(R.string.toast_failure)
            return
        }
        importRulesets(clipboard)
    }

    fun exportToClipboard() {
        val rulesetList = MmkvManager.decodeRoutingRulesets()
        if (rulesetList.isNullOrEmpty()) {
            toastError(R.string.toast_failure)
        } else {
            Utils.setClipboard(app, JsonUtil.toJson(rulesetList))
            toastSuccess(R.string.toast_success)
        }
    }

    fun importRulesets(content: String?) {
        if (isLoading.value) return
        launchLoading {
            if (content.isNullOrBlank()) {
                toastError(R.string.toast_failure)
                return@launchLoading
            }

            val result = withContext(Dispatchers.IO) {
                var realContent = content.trim()
                if (URLUtil.isNetworkUrl(realContent)) {
                    val fetched = HttpUtil.getUrlContent(UrlContentRequest(url = realContent, timeout = 10000))
                    if (fetched.isNullOrEmpty()) {
                        ensureActive()
                        val proxyUsername = SettingsManager.getSocksUsername()
                        val proxyPassword = SettingsManager.getSocksPassword()
                        val httpPort = SettingsManager.getHttpPort()
                        realContent = HttpUtil.getUrlContent(
                            UrlContentRequest(
                                url = realContent,
                                timeout = 10000,
                                httpPort = httpPort,
                                proxyUsername = proxyUsername,
                                proxyPassword = proxyPassword
                            )
                        ).orEmpty()
                    } else {
                        realContent = fetched
                    }
                }

                // A blocking download can finish after the user leaves Routing Settings.
                ensureActive()
                SettingsManager.resetRoutingRulesets(realContent)
            }

            finishImport(result)
        }
    }

    private fun finishImport(saved: List<RulesetItem>?) {
        if (saved == null) {
            toastError(R.string.toast_failure)
            return
        }
        replaceRules(saved)
        toastSuccess(R.string.toast_success)
    }
}

internal fun List<RulesetItem>.editableRulePosition(id: String, loading: Boolean): Int =
    if (loading) -1 else indexOfFirst { it.id == id }
