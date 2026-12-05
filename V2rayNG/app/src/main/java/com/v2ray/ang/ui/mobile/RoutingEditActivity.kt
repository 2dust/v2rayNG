package com.v2ray.ang.ui.mobile

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig.BUILTIN_OUTBOUND_TAGS
import com.v2ray.ang.AppConfig.TAG_PROXY
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.vm.RoutingEditViewModel
import kotlinx.coroutines.launch

private val ROUTING_NETWORK_OPTIONS = listOf("tcp", "udp", "tcp,udp")

class RoutingEditActivity : BaseComponentActivity() {
    private val viewModel: RoutingEditViewModel by viewModels()

    private val position by lazy { intent.getIntExtra("position", -1) }

    private var initial: RulesetItem? = null
    private lateinit var outboundSuggestions: List<String>
    private var canUseProcess: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()

        initial = viewModel.getRoutingRuleset(position)
        outboundSuggestions = viewModel.getOutboundSuggestions()
        canUseProcess = viewModel.canUseProcessRouting()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is RoutingEditViewModel.RoutingEditViewModelEvent.SaveSuccess,
                        is RoutingEditViewModel.RoutingEditViewModelEvent.DeleteSuccess -> {
                            finish()
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        RoutingEditScreen(
            position = position,
            initial = initial,
            outboundSuggestions = outboundSuggestions,
            canUseProcess = canUseProcess,
            onBackClick = { finish() },
            onSave = { ruleset -> viewModel.saveRuleset(position, ruleset) },
            onDelete = { viewModel.deleteRuleset(position) }
        )
    }
}

@Composable
fun RoutingEditScreen(
    position: Int,
    initial: RulesetItem?,
    outboundSuggestions: List<String>,
    canUseProcess: Boolean,
    onBackClick: () -> Unit,
    onSave: (RulesetItem) -> Unit,
    onDelete: () -> Unit
) {
    val scrollState = rememberScrollState()

    var remarks by rememberSaveable { mutableStateOf(initial?.remarks ?: "") }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var locked by rememberSaveable { mutableStateOf(initial?.locked == true) }
    var domain by rememberSaveable { mutableStateOf(initial?.domain) }
    var ip by rememberSaveable { mutableStateOf(initial?.ip) }
    var process by rememberSaveable { mutableStateOf(initial?.process) }
    var protocol by rememberSaveable { mutableStateOf(initial?.protocol) }
    var network by rememberSaveable { mutableStateOf(initial?.network ?: "") }
    var port by rememberSaveable { mutableStateOf(initial?.port ?: "") }
    var outboundTag by rememberSaveable {
        mutableStateOf(initial?.outboundTag ?: BUILTIN_OUTBOUND_TAGS.first())
    }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showOutboundDialog by rememberSaveable { mutableStateOf(false) }
    val selectedNetwork = network.ifBlank { "tcp,udp" }

    fun buildRuleset(): RulesetItem {
        val rulesetItem = SettingsManager.getRoutingRuleset(position) ?: RulesetItem()
        rulesetItem.apply {
            this.remarks = remarks
            this.locked = locked
            this.domain = domain
            this.ip = ip
            this.process = process
            this.protocol = protocol
            this.port = port.nullIfBlank()
            this.network = network.nullIfBlank()
            this.outboundTag = outboundTag.trim().ifEmpty { TAG_PROXY }
        }
        return rulesetItem
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.routing_settings_rule_title),
                onBackClick = onBackClick,
                actions = {
                    if (position >= 0) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                painterResource(R.drawable.ic_delete_24dp),
                                contentDescription = stringResource(R.string.acc_delete)
                            )
                        }
                    }
                    IconButton(onClick = {
                        val remarksErr = remarks.isBlank()
                        isRemarksError = remarksErr

                        val hasError = remarksErr
                        if (!hasError) {
                            onSave(buildRuleset())
                        }
                    }) {
                        Icon(
                            painterResource(R.drawable.ic_fab_check),
                            contentDescription = stringResource(R.string.acc_save)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(scrollState)
                .verticalScrollbar(scrollState)
                .padding(vertical = 8.dp)
        ) {
            FormTextField(
                label = stringResource(R.string.sub_setting_remarks),
                value = remarks,
                onValueChange = { remarks = it },
                isError = isRemarksError
            )
            SettingsSwitchItem(
                title = stringResource(R.string.routing_settings_locked),
                checked = locked,
                onCheckedChange = { locked = it }
            )
            Text(
                text = stringResource(R.string.routing_settings_tips),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            RoutingValueEditor(
                label = stringResource(R.string.routing_settings_domain),
                values = domain.orEmpty(),
                onValuesChange = { domain = it.ifEmpty { null } }
            )
            RoutingValueEditor(
                label = stringResource(R.string.routing_settings_ip),
                values = ip.orEmpty(),
                onValuesChange = { ip = it.ifEmpty { null } }
            )
            if (canUseProcess) {
                RoutingValueEditor(
                    label = stringResource(R.string.routing_settings_process),
                    values = process.orEmpty(),
                    onValuesChange = { process = it.ifEmpty { null } },
                    pickPackages = true
                )
            } else {
                FormTextField(
                    label = stringResource(R.string.routing_settings_process),
                    value = process.orEmpty().joinToString(","),
                    onValueChange = {},
                    enabled = false
                )
            }
            FormTextField(
                label = stringResource(R.string.routing_settings_port),
                value = port,
                onValueChange = { port = it }
            )
            RoutingValueEditor(
                label = stringResource(R.string.routing_settings_protocol),
                values = protocol.orEmpty(),
                onValuesChange = { protocol = it.ifEmpty { null } },
                entryHint = stringResource(R.string.routing_settings_protocol_tip)
            )
            FormDropdownField(
                label = stringResource(R.string.routing_settings_network),
                value = selectedNetwork,
                options = ROUTING_NETWORK_OPTIONS,
                onValueChange = { network = it }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FormDropdownField(
                    label = stringResource(R.string.routing_settings_outbound_tag),
                    placeholder = stringResource(
                        R.string.routing_settings_outbound_tag_hint,
                        stringResource(R.string.server_lab_remarks)
                    ),
                    value = outboundTag,
                    options = BUILTIN_OUTBOUND_TAGS.toList(),
                    onValueChange = { outboundTag = it },
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showOutboundDialog = true }) {
                    Icon(
                        painterResource(R.drawable.ic_search_24dp),
                        contentDescription = stringResource(R.string.title_file_chooser)
                    )
                }
            }
            Spacer(modifier = Modifier.height(36.dp))
            NavigationBarsSpacer()
        }

        if (showDeleteConfirm) {
            DeleteConfirmDialog(
                message = stringResource(R.string.confirm_delete_routing_rule),
                itemName = initial?.remarks.orEmpty(),
                onConfirm = onDelete,
                onDismiss = { showDeleteConfirm = false }
            )
        }
        if (showOutboundDialog) {
            ServerSelectListDialog(
                title = stringResource(R.string.routing_settings_outbound_tag),
                options = outboundSuggestions,
                selectedOption = outboundTag,
                onSelected = {
                    outboundTag = it
                    showOutboundDialog = false
                },
                onDismiss = { showOutboundDialog = false }
            )
        }
    }
}
