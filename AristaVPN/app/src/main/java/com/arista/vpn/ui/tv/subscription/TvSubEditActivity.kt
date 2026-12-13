package com.arista.vpn.ui.tv.subscription

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.SubscriptionItem
import com.arista.vpn.ui.mobile.base.BaseComponentActivity
import com.arista.vpn.util.LogUtil
import com.arista.vpn.vm.SubEditViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TvSubEditActivity : BaseComponentActivity() {
    private val viewModel: SubEditViewModel by viewModels()
    private val subId by lazy { intent.getStringExtra(EXTRA_SUBSCRIPTION_ID).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        SubEditViewModel.SubEditViewModelEvent.SaveSuccess,
                        SubEditViewModel.SubEditViewModelEvent.DeleteSuccess -> finish()
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val initial by produceState<SubscriptionItem?>(null, subId) {
            value = try {
                withContext(Dispatchers.IO) { viewModel.loadSubscription(subId) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription load failed (group=$subId)", e)
                viewModel.toastError(R.string.toast_failure)
                finish()
                null
            }
        }
        val item = initial
        if (item == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return
        }
        val profiles by produceState<List<String>?>(null) {
            value = try {
                withContext(Dispatchers.IO) { viewModel.getProfileSuggestions() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Subscription editor: profile suggestions failed", e)
                viewModel.toastError(R.string.toast_failure)
                emptyList()
            }
        }
        val busy by viewModel.isLoading.collectAsStateWithLifecycle()
        TvSubscriptionEditor(item, isExisting = subId.isNotEmpty(), busy, profiles,
            onBack = ::finish, onSave = { viewModel.saveSubscriptionWithCurrentMetadata(subId, it) },
            onDelete = { viewModel.deleteSubscription(subId) })
    }

    companion object {
        private const val EXTRA_SUBSCRIPTION_ID = "subId"

        internal fun createIntent(context: Context, subId: String?) =
            Intent(context, TvSubEditActivity::class.java).putExtra(EXTRA_SUBSCRIPTION_ID, subId)
    }
}
