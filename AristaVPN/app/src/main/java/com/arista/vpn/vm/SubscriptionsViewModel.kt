package com.arista.vpn.vm

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.SubscriptionCache
import com.arista.vpn.dto.entities.SubscriptionItem
import com.arista.vpn.extension.moveItem
import com.arista.vpn.handler.MmkvManager
import com.arista.vpn.handler.SettingsChangeManager
import com.arista.vpn.handler.SettingsManager
import com.arista.vpn.util.LogUtil
import com.arista.vpn.util.QRCodeDecoder
import com.arista.vpn.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SubscriptionsViewModel private constructor(application: Application, loadImmediately: Boolean) : BaseViewModel(application) {
    constructor(application: Application) : this(application, true)

    companion object {
        internal val deferredLoadFactory = viewModelFactory {
            initializer { SubscriptionsViewModel(checkNotNull(this[APPLICATION_KEY]), loadImmediately = false) }
        }
    }

    private var qrCodeJob: Job? = null
    private val _qrCode = MutableStateFlow<Bitmap?>(null)
    internal val qrCode = _qrCode.asStateFlow()
    private val subscriptions: MutableList<SubscriptionCache> =
        if (loadImmediately) MmkvManager.decodeSubscriptions().toMutableList() else mutableListOf()

    private val _subsFlow = MutableStateFlow(subscriptions.toList())
    val subsFlow: StateFlow<List<SubscriptionCache>> = _subsFlow.asStateFlow()
    private val storage = Mutex()

    internal fun reloadInBackground() = editStoredList("reload") { reload() }

    internal fun setEnabled(subId: String, enabled: Boolean) = editStoredList("set enabled", subId) {
        val current = MmkvManager.decodeSubscription(subId) ?: return@editStoredList
        update(subId, current.copy(enabled = enabled))
    }

    internal fun moveById(fromId: String, toId: String) = editStoredList("move", fromId) {
        move(subscriptions.indexOfFirst { it.guid == fromId }, subscriptions.indexOfFirst { it.guid == toId })
    }

    internal fun removeInBackground(subId: String) = editStoredList("remove", subId) {
        // Deleting the last group can create a replacement Default group.
        if (remove(subId)) reload()
    }

    private fun editStoredList(operation: String, id: String? = null, edit: () -> Unit) =
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // An edit queued before an onResume reload must be visible to that reload.
                storage.withLock { withContext(Dispatchers.IO) { edit() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription list: $operation failed (group=$id)", e)
                toastError(R.string.toast_failure)
            }
        }

    fun getAll(): List<SubscriptionCache> = subscriptions.toList()

    fun reload() {
        subscriptions.clear()
        subscriptions.addAll(MmkvManager.decodeSubscriptions())
        _subsFlow.value = subscriptions.toList()
    }

    fun remove(subId: String): Boolean {
        val changed = subscriptions.removeAll { it.guid == subId }
        if (changed) {
            SettingsManager.removeSubscriptionWithDefault(subId)
            SettingsChangeManager.makeSetupGroupTab()
        }
        _subsFlow.value = subscriptions.toList()
        return changed
    }

    fun update(subId: String, item: SubscriptionItem) {
        val idx = subscriptions.indexOfFirst { it.guid == subId }
        if (idx >= 0) {
            subscriptions[idx] = SubscriptionCache(subId, item)
            MmkvManager.encodeSubscription(subId, item)
        }
        _subsFlow.value = subscriptions.toList()
    }

    internal fun shareQRCode(url: String) {
        dismissQRCode()
        qrCodeJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) { QRCodeDecoder.createQRCode(url) }
            if (bitmap == null) toastError(R.string.toast_failure)
            _qrCode.value = bitmap
        }
    }

    fun shareClipboard(url: String) {
        Utils.setClipboard(app, url)
        toastSuccess(R.string.toast_success)
    }

    internal fun dismissQRCode() {
        qrCodeJob?.cancel()
        qrCodeJob = null
        _qrCode.value = null
    }

    fun move(fromPosition: Int, toPosition: Int) {
        if (subscriptions.moveItem(fromPosition, toPosition)) {
            MmkvManager.encodeSubsList(subscriptions.mapTo(mutableListOf()) { it.guid })
            SettingsChangeManager.makeSetupGroupTab()
            _subsFlow.value = subscriptions.toList()
        }
    }

    fun updateSubscriptionsOnly(subId: String? = null) {
        SubscriptionUpdateViewModel(app).updateSubscriptionsOnly(
            subId = subId,
            onLoadingStateChanged = { loading -> setLoading(loading) },
            onUpdated = { reload() }
        )
    }
}
