package com.v2ray.ang.ui.tv.server

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult.finishDeleted
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult.finishSaved
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.ServerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TvOutboundEditorActivity : BaseComponentActivity() {
    private val viewModel: ServerViewModel by viewModels()
    private val type by lazy {
        requireNotNull(EConfigType.fromInt(intent.getIntExtra("createConfigType", -1)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = type.toString()
    }

    @Composable
    override fun ScreenContent() {
        val guid = intent.getStringExtra("guid").orEmpty()
        val loaded by produceState<ProfileItem?>(null) {
            try {
                value = withContext(Dispatchers.IO) { viewModel.loadConfig(guid, type) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load outbound (guid=$guid)", e)
                viewModel.toastError(R.string.toast_failure)
                finish()
            }
        }
        val initial = loaded
        if (initial == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return
        }

        val selected = intent.getBooleanExtra("isSelected", false)
        val busy by viewModel.isLoading.collectAsStateWithLifecycle()
        LaunchedEffect(viewModel) {
            viewModel.viewModelEvent.collect { event ->
                when (event) {
                    is ServerViewModel.ProfileSaved -> finishSaved(event.guid, selected && intent.getBooleanExtra("isRunning", false))
                    ServerViewModel.ProfileDeleted -> finishDeleted(guid)
                }
            }
        }
        TvOutboundEditor(
            initial, guid.isNotEmpty() && !selected, busy, ::finish,
            onSave = { viewModel.saveOutbound(guid, intent.getStringExtra("subscriptionId"), it) },
            onDelete = { viewModel.deleteOutbound(guid) },
            onFetchFingerprint = viewModel::fetchCertificateFingerprint
        )
    }

    internal companion object {
        fun shouldRestartService(result: Intent, selectedGuid: String?): Boolean {
            if (result.getStringExtra(ProfileEditorResult.EXTRA_ACTION) != ProfileEditorResult.ACTION_SAVED) return false
            return result.getBooleanExtra(ProfileEditorResult.EXTRA_RESTART_SERVICE, false) ||
                    result.getStringExtra(ProfileEditorResult.EXTRA_GUID) == selectedGuid
        }

        fun supports(type: EConfigType) = when (type) {
            EConfigType.VMESS, EConfigType.VLESS, EConfigType.SHADOWSOCKS, EConfigType.SOCKS, EConfigType.HTTP,
            EConfigType.TROJAN, EConfigType.WIREGUARD, EConfigType.HYSTERIA2, EConfigType.MASQUE -> true
            else -> false
        }

        fun createIntent(context: Context, type: EConfigType, guid: String?, subscriptionId: String, selected: Boolean, running: Boolean) =
            Intent(context, TvOutboundEditorActivity::class.java).apply {
                putExtra("createConfigType", type.value)
                putExtra("guid", guid)
                putExtra("subscriptionId", subscriptionId)
                putExtra("isSelected", selected)
                putExtra("isRunning", running)
            }
    }
}
