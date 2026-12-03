package com.v2ray.ang.ui.tv.subscription

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.BaseViewModelEvent
import com.v2ray.ang.vm.SubEditViewModel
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
                        SubEditViewModel.SubEditViewModelEvent.DeleteSuccess,
                        BaseViewModelEvent.FinishActivity -> finish()
                    }
                }
            }
        }
        viewModel.loadEditor(subId)
    }

    @Composable
    override fun ScreenContent() {
        val item by viewModel.initial.collectAsStateWithLifecycle()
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
            onBack = ::finish, onSave = { viewModel.saveEditor(subId, it) }, onDelete = { viewModel.deleteSubscription(subId) })
    }

    companion object {
        private const val EXTRA_SUBSCRIPTION_ID = "subId"

        internal fun createIntent(context: Context, subId: String?) =
            Intent(context, TvSubEditActivity::class.java).putExtra(EXTRA_SUBSCRIPTION_ID, subId)
    }
}
