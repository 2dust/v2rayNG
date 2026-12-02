package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class SubscriptionUpdateOption(val setting: String) {
    Update(AppConfig.PREF_UPDATE_SUBSCRIPTION),
    Test(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION),
    RemoveInvalid(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST),
    Sort(AppConfig.PREF_AUTO_SORT_AFTER_TEST);

    fun isAvailable(options: Set<SubscriptionUpdateOption>) = this == Update || this == Test || Test in options
}

class SubscriptionUpdateViewModel(application: Application) : BaseViewModel(application) {
    private val optionStorage = Mutex()
    private val _options = MutableStateFlow<Set<SubscriptionUpdateOption>>(emptySet())
    internal val options = _options.asStateFlow()

    internal fun loadOptions() = withUpdateOptions {
        _options.value = SubscriptionUpdateOption.entries.filterTo(mutableSetOf()) { MmkvManager.decodeSettingsBool(it.setting, false) }
    }

    internal fun setOption(option: SubscriptionUpdateOption, enabled: Boolean) = withUpdateOptions {
        val current = _options.value
        if (option.isAvailable(current) && MmkvManager.encodeSettings(option.setting, enabled)) {
            _options.value = if (enabled) current + option else current - option
        }
    }

    internal fun updateFromOptions(subId: String?, onUpdated: () -> Unit) = withUpdateOptions {
        // Match the existing update entry point: the Update checkbox controls the
        // download stage of a background test job, not a direct refresh.
        if (SubscriptionUpdateOption.Test in _options.value) {
            updateSubscriptionsMore(subId)
        } else withContext(Dispatchers.Main) {
            if (!isLoading.value) updateSubscriptionsOnly(subId, onUpdated = onUpdated)
        }
    }

    private fun withUpdateOptions(block: suspend () -> Unit) = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            optionStorage.withLock { withContext(Dispatchers.IO) { block() } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Subscription update options failed", e)
            toastError(R.string.toast_failure)
        }
    }

    fun updateSubscriptions(
        subId: String? = null,
        onLoadingStateChanged: ((Boolean) -> Unit)? = null,
        onUpdated: (() -> Unit)? = null
    ) {
        val autoTestAfterUpdateSubscription = MmkvManager.decodeSettingsBool(
            AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, false
        )

        when {
            // If auto test is enabled, trigger background service for long-running task
            autoTestAfterUpdateSubscription -> updateSubscriptionsMore(subId, onUpdated)
            // Perform local update with UI loading state
            else -> updateSubscriptionsOnly(subId, onLoadingStateChanged, onUpdated)
        }
    }

    fun updateSubscriptionsOnly(
        subId: String? = null,
        onLoadingStateChanged: ((Boolean) -> Unit)? = null,
        onUpdated: (() -> Unit)? = null
    ) {
        launchLoading {
            onLoadingStateChanged?.invoke(true)
            try {
                val result = withContext(Dispatchers.IO) {
                    if (subId != null) {
                        val subCache = MmkvManager.decodeSubscriptions().find { it.guid == subId }
                        if (subCache != null) {
                            AngConfigManager.updateConfigViaSub(subCache)
                        } else {
                            SubscriptionUpdateResult()
                        }
                    } else {
                        AngConfigManager.updateConfigViaSubAll()
                    }
                }

                when {
                    result.successCount + result.failureCount + result.skipCount == 0 ->
                        toast(R.string.title_update_subscription_no_subscription)

                    result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                        toast(
                            getQuantityString(
                                R.plurals.title_update_config_count,
                                result.configCount,
                                result.configCount,
                            )
                        )

                    else ->
                        toast(
                            getString(
                                R.string.title_update_subscription_result,
                                result.configCount,
                                result.successCount,
                                result.failureCount,
                                result.skipCount
                            )
                        )
                }
                if (result.configCount > 0) {
                    SettingsChangeManager.makeSetupGroupTab()
                }
                onUpdated?.invoke()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                toastError(R.string.toast_failure)
            } finally {
                onLoadingStateChanged?.invoke(false)
            }
        }
    }

    fun updateSubscriptionsMore(subId: String? = null, onUpdated: (() -> Unit)? = null) {
        SettingsChangeManager.makeSetupGroupTab()
        val subIds = if (subId != null) {
            listOf(subId)
        } else {
            MmkvManager.decodeSubscriptions()
                .filter { it.subscription.enabled && it.subscription.url.isNotEmpty() }
                .map { it.guid }
        }

        if (subIds.isNotEmpty()) {
            MessageHelper.sendMsg2SubscriptionService(
                app,
                SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_START, false, subIds)
            )
        }

        toast(R.string.subscription_updater_job_tips)
        onUpdated?.invoke()
    }
}
