package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SubscriptionUpdateViewModel(application: Application) : BaseViewModel(application) {

    fun getUpdatableSubscriptions(): List<SubscriptionCache> {
        return MmkvManager.decodeSubscriptions()
            .filter { it.subscription.enabled && it.subscription.hasUpdateSource() }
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

                if (result.backgroundCount > 0) toastBackgroundUpdate(hasConfigLinks = true)
                when {
                    // The progress of these groups is in the notification; skipped groups add nothing to that.
                    result.backgroundCount > 0 && result.successCount + result.failureCount == 0 -> Unit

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

    fun updateSubscriptionsMore(
        subIds: List<String>? = null,
        onUpdated: (() -> Unit)? = null
    ) {
        if (subIds.isNullOrEmpty()) {
            onUpdated?.invoke()
            return
        }

        SettingsChangeManager.makeSetupGroupTab()
        MessageHelper.sendMsg2SubscriptionService(
            app,
            SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_START, false, subIds)
        )

        viewModelScope.launch {
            toastBackgroundUpdate(
                hasConfigLinks = withContext(Dispatchers.IO) {
                    subIds.any { MmkvManager.decodeSubscription(it)?.configLinkList()?.isNotEmpty() == true }
                }
            )
        }
        onUpdated?.invoke()
    }

    private suspend fun toastBackgroundUpdate(hasConfigLinks: Boolean) {
        val waits = hasConfigLinks && MessageHelper.isCoreStarted(app)
        toast(if (waits) R.string.subscription_update_waits_for_vpn else R.string.subscription_updater_job_tips)
    }
}
