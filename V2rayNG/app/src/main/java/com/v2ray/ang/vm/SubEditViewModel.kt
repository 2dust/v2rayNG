package com.v2ray.ang.vm

import android.app.Application
import android.text.TextUtils
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class SubscriptionEditError { Remarks, Url, Interval }

internal fun SubscriptionItem.invalidSettings(): SubscriptionEditError? = when {
    url.isNotEmpty() && (!Utils.isValidUrl(url) || (!allowInsecureUrl && !Utils.isValidSubUrl(url))) -> SubscriptionEditError.Url
    autoUpdate && updateInterval < AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES -> SubscriptionEditError.Interval
    else -> null
}

internal fun SubscriptionItem.withSubscriptionMetadata(current: SubscriptionItem): SubscriptionItem =
    copy(addedTime = current.addedTime, lastUpdated = current.lastUpdated, usageInfo = current.usageInfo)

class SubEditViewModel(application: Application) : BaseViewModel(application) {
    private val _initial = MutableStateFlow<SubscriptionItem?>(null)
    internal val initial = _initial.asStateFlow()
    private val _validation = MutableStateFlow<SubscriptionEditError?>(null)
    internal val validation = _validation.asStateFlow()
    private val _profiles = MutableStateFlow<List<String>?>(null)
    internal val profiles = _profiles.asStateFlow()
    private var profileLoad: Job? = null

    sealed interface SubEditViewModelEvent : ViewModelEvent {
        object SaveSuccess : SubEditViewModelEvent
        object DeleteSuccess : SubEditViewModelEvent
    }

    fun getProfileSuggestions(): List<String> {
        return SettingsManager.getProfileRemarks(
            excludeConfigTypes = setOf(
                EConfigType.CUSTOM,
                EConfigType.CUSTOM_OUTBOUND,
                EConfigType.POLICYGROUP,
                EConfigType.PROXYCHAIN,
            )
        )
    }

    fun loadSubscription(subId: String): SubscriptionItem {
        return MmkvManager.decodeSubscription(subId) ?: SubscriptionItem()
    }

    fun saveSubscription(editSubId: String, subItem: SubscriptionItem) {
        if (TextUtils.isEmpty(subItem.remarks) || subItem.invalidSettings() != null) return
        writeSubscription(editSubId, subItem)
        toastSuccess(R.string.toast_success)
        viewModelScope.launch {
            _viewModelEvent.send(SubEditViewModelEvent.SaveSuccess)
        }
    }

    fun deleteSubscription(editSubId: String) {
        if (editSubId.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                deleteStoredSubscription(editSubId)
                _viewModelEvent.send(SubEditViewModelEvent.DeleteSuccess)
            }
        }
    }

    internal fun loadEditor(id: String) {
        if (_initial.value != null) return
        runEditorOperation("load", id) {
            _initial.value = withContext(Dispatchers.IO) { loadStoredSubscription(id) }
        }
    }

    internal fun loadEditorProfiles() {
        if (_profiles.value != null || profileLoad?.isActive == true) return
        profileLoad = viewModelScope.launch {
            try {
                _profiles.value = withContext(Dispatchers.IO) { getProfileSuggestions() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription editor: profile suggestions failed", e)
                _profiles.value = emptyList()
                toastError(R.string.toast_failure)
            }
        }
    }

    internal fun saveEditor(id: String, item: SubscriptionItem): SubscriptionEditError? {
        val invalid = if (item.remarks.isBlank()) SubscriptionEditError.Remarks else item.invalidSettings()
        _validation.value = invalid
        if (invalid != null) return invalid
        runEditorOperation("save", id) {
            withContext(Dispatchers.IO) {
                // Read metadata again: a refresh can finish after this editor was opened.
                val current = loadStoredSubscription(id)
                writeSubscription(id.ifBlank { Utils.getUuid() }, item.withSubscriptionMetadata(current))
            }
            toastSuccess(R.string.toast_success)
            _viewModelEvent.send(SubEditViewModelEvent.SaveSuccess)
        }
        return null
    }

    internal fun deleteEditor(id: String) {
        if (id.isBlank()) return
        runEditorOperation("delete", id) {
            withContext(Dispatchers.IO) { deleteStoredSubscription(id) }
            _viewModelEvent.send(SubEditViewModelEvent.DeleteSuccess)
        }
    }

    private fun loadStoredSubscription(id: String): SubscriptionItem =
        if (id.isBlank()) SubscriptionItem() else checkNotNull(MmkvManager.decodeSubscription(id))

    private fun writeSubscription(id: String, item: SubscriptionItem) {
        MmkvManager.encodeSubscription(id, item)
        SubscriptionUpdater.syncOne(subId = id)
        SettingsChangeManager.makeSetupGroupTab()
    }

    private fun deleteStoredSubscription(id: String) {
        SettingsManager.removeSubscriptionWithDefault(id)
        SettingsChangeManager.makeSetupGroupTab()
    }

    private fun runEditorOperation(operation: String, id: String, block: suspend () -> Unit) {
        if (isLoading.value) return
        launchLoading {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription editor: $operation failed (group=$id)", e)
                toastError(R.string.toast_failure)
                if (_initial.value == null) finishActivity()
            }
        }
    }
}
