package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class RoutingEditViewModel(application: Application) : BaseViewModel(application) {

    sealed interface RoutingEditViewModelEvent : ViewModelEvent {
        object SaveSuccess : RoutingEditViewModelEvent
        object DeleteSuccess : RoutingEditViewModelEvent
    }

    fun getRoutingRuleset(position: Int): RulesetItem? {
        return SettingsManager.getRoutingRuleset(position)
    }

    fun getOutboundSuggestions(): List<String> {
        return SettingsManager.getProfileRemarks()
    }

    fun canUseProcessRouting(): Boolean {
        return SettingsManager.canUseProcessRouting()
    }

    internal fun getRoutingRuleset(id: String): RulesetItem? = SettingsManager.getRoutingRuleset(id)

    internal fun saveRuleset(id: String?, draft: RulesetItem) {
        if (draft.remarks.isNullOrBlank()) return
        changeRuleset(id, RoutingEditViewModelEvent.SaveSuccess) {
            SettingsManager.saveRoutingRuleset(id, draft)
        }
    }

    internal fun deleteRuleset(id: String) = changeRuleset(id, RoutingEditViewModelEvent.DeleteSuccess) {
        SettingsManager.removeRoutingRuleset(id)
    }

    private fun changeRuleset(id: String?, event: RoutingEditViewModelEvent, write: () -> Boolean) {
        if (isLoading.value) return
        launchLoading {
            try {
                if (!withContext(Dispatchers.IO) { write() }) {
                    LogUtil.w(AppConfig.TAG, "Failed to persist routing rule (ruleId=$id, action=${event.javaClass.simpleName})")
                    toastError(R.string.toast_failure)
                    return@launchLoading
                }
                if (event == RoutingEditViewModelEvent.SaveSuccess) toastSuccess(R.string.toast_success)
                _viewModelEvent.send(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to persist routing rule (ruleId=$id, action=${event.javaClass.simpleName})", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun saveRuleset(position: Int, rulesetItem: RulesetItem) {
        if (rulesetItem.remarks.isNullOrEmpty()) {
            return
        }
        if (position < 0 && rulesetItem.id.isEmpty()) {
            rulesetItem.id = UUID.randomUUID().toString()
        }
        SettingsManager.saveRoutingRuleset(position, rulesetItem)
        toastSuccess(R.string.toast_success)
        viewModelScope.launch {
            _viewModelEvent.send(RoutingEditViewModelEvent.SaveSuccess)
        }
    }

    fun deleteRuleset(position: Int) {
        if (position >= 0) {
            viewModelScope.launch(Dispatchers.IO) {
                SettingsManager.removeRoutingRuleset(position)
                _viewModelEvent.send(RoutingEditViewModelEvent.DeleteSuccess)
            }
        }
    }
}
