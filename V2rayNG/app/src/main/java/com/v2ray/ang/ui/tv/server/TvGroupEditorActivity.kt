package com.v2ray.ang.ui.tv.server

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
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult.finishDeleted
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult.finishSaved
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.ServerViewModel
import kotlinx.coroutines.CancellationException

class TvGroupEditorActivity : BaseComponentActivity() {
    private val viewModel: ServerViewModel by viewModels()

    @Composable
    override fun ScreenContent() {
        val guid = intent.getStringExtra("guid").orEmpty()
        val type = requireNotNull(EConfigType.fromInt(intent.getIntExtra("createConfigType", 0)))
        val source by produceState<ServerViewModel.GroupSource?>(null) {
            try {
                value = viewModel.loadGroup(guid, type)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load group profile (guid=$guid)", e)
                viewModel.toastError(R.string.toast_failure)
                finish()
            }
        }
        val group = source
        if (group == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return
        }
        LaunchedEffect(group) {
            viewModel.viewModelEvent.collect { event ->
                when (event) {
                    is ServerViewModel.GroupSaved -> finishSaved(event.guid, group.selected && intent.getBooleanExtra("isRunning", false))
                    is ServerViewModel.GroupDeleted -> finishDeleted(event.guid)
                }
            }
        }
        val busy by viewModel.isLoading.collectAsStateWithLifecycle()
        val subscriptionId = intent.getStringExtra("subscriptionId").orEmpty()
        fun save(profile: ProfileItem) {
            if (profile.subscriptionId.isEmpty()) profile.subscriptionId = subscriptionId
            viewModel.saveGroup(guid, profile)
        }
        val onDelete: (() -> Unit)? = if (guid.isNotEmpty() && !group.selected) ({ viewModel.deleteGroup(guid) }) else null
        if (type == EConfigType.PROXYCHAIN) {
            TvProxyChainEditor(group, busy, ::finish, ::save, onDelete)
        } else {
            val initial = if (guid.isEmpty()) subscriptionId else group.profile.policyGroupSubscriptionId
            TvPolicyGroupEditor(group, initial, busy, ::finish, ::save, onDelete)
        }
    }
}
