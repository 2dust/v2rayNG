package com.v2ray.ang.ui.tv.server

import android.content.Context
import android.content.Intent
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
import com.v2ray.ang.handler.MmkvManager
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

    private data class Source(val profile: ProfileItem, val subscriptions: Map<String, String>)

    @Composable
    override fun ScreenContent() {
        val guid = intent.getStringExtra("guid").orEmpty()
        val type = requireNotNull(EConfigType.fromInt(intent.getIntExtra("createConfigType", -1)))
        val subscriptionId = intent.getStringExtra("subscriptionId").orEmpty()
        val loaded by produceState<Source?>(null) {
            try {
                value = withContext(Dispatchers.IO) {
                    val profile = viewModel.loadConfig(guid, type)
                    if (profile.subscriptionId.isEmpty()) profile.subscriptionId = subscriptionId
                    val subscriptions = if (type == EConfigType.POLICYGROUP) {
                        MmkvManager.decodeSubscriptions().associate { it.guid to it.subscription.remarks.ifBlank { it.guid } }
                    } else emptyMap()
                    Source(profile, subscriptions)
                }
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
        val profile = initial.profile
        val canDelete = guid.isNotEmpty() && !selected
        fun delete() = viewModel.deleteOutbound(guid)
        fun saveGroup(draft: ProfileItem) = viewModel.saveGroup(guid, draft)
        when (type) {
            EConfigType.POLICYGROUP -> TvPolicyGroupEditor(
                profile, initial.subscriptions, if (guid.isEmpty()) subscriptionId else profile.policyGroupSubscriptionId,
                busy, ::finish, ::saveGroup, if (canDelete) ::delete else null, viewModel::policyFallbacks
            )
            EConfigType.PROXYCHAIN -> TvProxyChainEditor(
                profile, busy, ::finish, ::saveGroup, if (canDelete) ::delete else null,
                loadMembers = { name -> MmkvManager.proxyChainMemberRemarks(guid, profile.copy(remarks = name)) }
            )
            else -> TvOutboundEditor(
                profile, canDelete, busy, ::finish,
                onSave = { viewModel.saveOutbound(guid, subscriptionId, it) },
                onDelete = ::delete, onFetchFingerprint = viewModel::fetchCertificateFingerprint
            )
        }
    }

    internal companion object {
        fun shouldRestartService(result: Intent, selectedGuid: String?): Boolean {
            if (result.getStringExtra(ProfileEditorResult.EXTRA_ACTION) != ProfileEditorResult.ACTION_SAVED) return false
            return result.getBooleanExtra(ProfileEditorResult.EXTRA_RESTART_SERVICE, false) ||
                    result.getStringExtra(ProfileEditorResult.EXTRA_GUID) == selectedGuid
        }

        fun supports(type: EConfigType) = when (type) {
            EConfigType.VMESS, EConfigType.VLESS, EConfigType.SHADOWSOCKS, EConfigType.SOCKS, EConfigType.HTTP,
            EConfigType.TROJAN, EConfigType.WIREGUARD, EConfigType.HYSTERIA2, EConfigType.MASQUE,
            EConfigType.POLICYGROUP, EConfigType.PROXYCHAIN -> true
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
