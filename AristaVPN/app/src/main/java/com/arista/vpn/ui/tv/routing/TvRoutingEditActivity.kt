package com.arista.vpn.ui.tv.routing

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.RulesetItem
import com.arista.vpn.ui.mobile.base.BaseComponentActivity
import com.arista.vpn.ui.tv.compose.TvIconButton
import com.arista.vpn.ui.tv.compose.requestFocusWhenReady
import com.arista.vpn.util.LogUtil
import com.arista.vpn.vm.RoutingEditViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TvRoutingEditActivity : BaseComponentActivity() {
    private val viewModel: RoutingEditViewModel by viewModels()
    private val ruleId by lazy { intent.getStringExtra(EXTRA_RULE_ID) }
    private var form by mutableStateOf<TvRoutingRuleForm?>(null)
    private var loadFailed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                form = withContext(Dispatchers.IO) {
                    val id = ruleId
                    val initial = id?.let(viewModel::getRoutingRuleset)
                    if (id != null && initial == null) return@withContext null
                    TvRoutingRuleForm(
                        initial, viewModel.canUseProcessRouting(),
                        (AppConfig.BUILTIN_OUTBOUND_TAGS + viewModel.getOutboundSuggestions()).distinct()
                    )
                }
                if (form == null) {
                    LogUtil.w(AppConfig.TAG, "Routing rule not found (ruleId=$ruleId)")
                    loadFailed = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load routing rule (ruleId=$ruleId)", e)
                loadFailed = true
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    if (event is RoutingEditViewModel.RoutingEditViewModelEvent) finish()
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val loaded = form
        if (loaded != null) {
            val busy by viewModel.isLoading.collectAsStateWithLifecycle()
            TvRoutingRuleEditor(loaded, busy, ::finish, { viewModel.saveRuleset(ruleId, it) },
                { ruleId?.let(viewModel::deleteRuleset) })
        } else if (loadFailed) {
            val back = remember { FocusRequester() }
            Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.Start) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    ::finish, focusRequester = back, contentDescription = stringResource(R.string.acc_back))
                Text(stringResource(R.string.toast_failure))
            }
            LaunchedEffect(back) { requestFocusWhenReady(back) }
        } else {
            // Do not focus a temporary toolbar that disappears as soon as the form loads.
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }

    companion object {
        private const val EXTRA_RULE_ID = "rule_id"

        internal fun createIntent(context: Context, id: String?): Intent =
            Intent(context, TvRoutingEditActivity::class.java).putExtra(EXTRA_RULE_ID, id)
    }
}

internal data class TvRoutingRuleForm(val initial: RulesetItem?, val canUseProcess: Boolean, val outboundChoices: List<String>)
