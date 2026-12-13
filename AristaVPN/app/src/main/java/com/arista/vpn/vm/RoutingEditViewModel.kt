package com.arista.vpn.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.RulesetItem
import com.arista.vpn.handler.MmkvManager
import com.arista.vpn.handler.SettingsManager
import com.arista.vpn.util.LogUtil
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

    internal fun getRoutingRuleset(id: String): RulesetItem? =
        MmkvManager.decodeRoutingRulesets()?.firstOrNull { it.id == id }

    internal fun saveRuleset(id: String?, draft: RulesetItem) {
        if (draft.remarks.isNullOrBlank()) return
        changeRuleset(id, RoutingEditViewModelEvent.SaveSuccess) {
            persistRuleset(id, draft)
        }
    }

    internal fun deleteRuleset(id: String) = changeRuleset(id, RoutingEditViewModelEvent.DeleteSuccess) {
        removeStoredRuleset(id)
    }

    internal fun persistRuleset(id: String?, draft: RulesetItem): Boolean {
        val rules = MmkvManager.decodeRoutingRulesets() ?: mutableListOf()
        if (id == null) {
            rules.add(0, draft.copy(id = UUID.randomUUID().toString()))
        } else if (!rules.updateRoutingRule(id, draft, canUseProcessRouting())) {
            return false
        }
        return MmkvManager.encodeRoutingRulesets(rules)
    }

    internal fun removeStoredRuleset(id: String): Boolean {
        val rules = MmkvManager.decodeRoutingRulesets() ?: return false
        val index = rules.indexOfFirst { it.id == id }
        if (index < 0) return false
        rules.removeAt(index)
        return MmkvManager.encodeRoutingRulesets(rules)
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

internal fun MutableList<RulesetItem>.updateRoutingRule(id: String, draft: RulesetItem, canUseProcess: Boolean): Boolean {
    val index = indexOfFirst { it.id == id }
    if (index < 0) return false
    val stored = this[index]
    this[index] = draft.copy(id = stored.id, enabled = stored.enabled, process = if (canUseProcess) draft.process else stored.process)
    return true
}
