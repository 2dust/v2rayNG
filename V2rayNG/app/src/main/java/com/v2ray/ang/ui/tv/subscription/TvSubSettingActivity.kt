package com.v2ray.ang.ui.tv.subscription

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.SubscriptionUpdateViewModel
import com.v2ray.ang.vm.SubscriptionsViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class TvSubSettingActivity : BaseComponentActivity() {
    private val subscriptions: SubscriptionsViewModel by viewModels { SubscriptionsViewModel.deferredLoadFactory }
    private val updates: SubscriptionUpdateViewModel by viewModels()
    private var listReady by mutableStateOf(false)
    private var reloadJob: Job? = null

    override fun onResume() {
        super.onResume()
        reload()
    }

    @Composable
    override fun ScreenContent() {
        val updating by updates.isLoading.collectAsStateWithLifecycle()
        TvSubscriptionList(subscriptions, listReady, updating, ::finish, ::openEditor, ::updateSubscriptions,
            updates::getUpdatableSubscriptions, ::setUpdateOption, ::updateSubscriptionsMore)
    }

    private fun reload() {
        reloadJob?.cancel()
        // On return from the editor, wait for the new list before restoring row focus.
        reloadJob = lifecycleScope.launch {
            listReady = false
            subscriptions.reloadInBackground().join()
            listReady = true
        }
    }

    private fun setUpdateOption(setting: String, enabled: Boolean) {
        val updater = updates
        updater.viewModelScope.launch(tvSubscriptionUpdateIo) {
            if (!MmkvManager.encodeSettings(setting, enabled)) {
                LogUtil.e(AppConfig.TAG, "Could not save subscription update option: $setting")
                updater.toastError(R.string.toast_failure)
            }
        }
    }

    private fun updateSubscriptions(subId: String?) {
        val updater = updates
        val list = subscriptions
        if (!updater.isLoading.value) {
            updater.updateSubscriptionsOnly(subId, onUpdated = { list.reloadInBackground() })
        }
    }

    private fun updateSubscriptionsMore(subIds: List<String>) {
        val updater = updates
        updater.viewModelScope.launch(tvSubscriptionUpdateIo) {
            updater.updateSubscriptionsMore(subIds)
        }
    }

    private fun openEditor(subId: String?) {
        startActivity(TvSubEditActivity.createIntent(this, subId))
    }
}
