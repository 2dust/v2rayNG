package com.v2ray.ang.ui.tv.routing

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.apppicker.TvAppPickerActivity
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvSearchableOptionsDialog
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.recordTvEditorState
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.tvFormImeClearance
import com.v2ray.ang.ui.tv.settings.TvSettingsListDialog

private enum class Control { Back, Save, Delete, Remarks, Locked, Domain, Ip, Process, Packages, Port, Protocol, Network, Outbound }
private enum class Modal { Network, Outbound, Delete }
private val textControls = listOf(Control.Remarks, Control.Domain, Control.Ip, Control.Process, Control.Port, Control.Protocol)
private const val DefaultNetwork = "tcp,udp"
private val networkOptions = listOf("tcp", "udp", DefaultNetwork).map { it to it }

@Composable
internal fun TvRoutingRuleEditor(form: TvRoutingRuleForm, busy: Boolean, onBack: () -> Unit, onSave: (RulesetItem) -> Unit, onDelete: () -> Unit) {
    val (initial, canUseProcess, outboundChoices) = form
    val targets = remember { Control.entries.associateWith { FocusRequester() } }
    val back = targets.getValue(Control.Back)
    val toolbar = if (initial == null) listOf(Control.Back, Control.Save) else listOf(Control.Back, Control.Save, Control.Delete)
    val fields = remember(canUseProcess) {
        Control.entries.dropWhile { it != Control.Remarks }.filter { it != Control.Packages || canUseProcess }
            .filter { it != Control.Process || canUseProcess }
    }
    val editors = textControls.associateWith { control -> key(control) { rememberTvTextFieldState(targets.getValue(control), restoreEditing = true) } }
    val savedControl = rememberSaveable { mutableStateOf(Control.Back) }
    var focused by remember { mutableStateOf(savedControl.value) }
    var modal by rememberSaveable { mutableStateOf<Modal?>(null) }
    var restoreTarget by remember { mutableStateOf<Control?>(savedControl.value) }
    var remarksError by rememberSaveable { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    recordTvEditorState(focused, savedControl, enabled = windowFocused && modal == null && restoreTarget == null)

    fun track(control: Control) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && modal == null) {
            focused = control
            if (restoreTarget == control) restoreTarget = null
        }
    }

    fun fieldNavigation(control: Control) = Modifier.focusProperties {
        val index = fields.indexOf(control)
        start = back
        end = FocusRequester.Cancel
        up = fields.getOrNull(index - 1)?.let(targets::getValue) ?: back
        down = fields.getOrNull(index + 1)?.let(targets::getValue) ?: FocusRequester.Cancel
    }

    fun closeDialog(control: Control) {
        modal = null
        restoreTarget = control
    }

    fun moveFromPackages(control: Control): Boolean {
        // A D-pad press takes precedence over the focus request queued by the picker result.
        restoreTarget = null
        if (!targets.getValue(control).requestFocus()) restoreTarget = control
        return true
    }

    LaunchedEffect(windowFocused, modal, restoreTarget) {
        val control = restoreTarget ?: return@LaunchedEffect
        if (!windowFocused || modal != null) return@LaunchedEffect
        if (editors.values.none { it.isEditing }) {
            val target = control.takeIf { it in toolbar || it in fields } ?: Control.Back
            requestFocusWhenReady(targets.getValue(target), back)
        }
        restoreTarget = null
    }
    BackHandler(enabled = busy) { }

    val inputs = textControls.associateWith { control ->
        key(control) {
            rememberTextFieldState(when (control) {
                Control.Remarks -> initial?.remarks.orEmpty()
                Control.Domain -> initial?.domain?.joinToString(",").orEmpty()
                Control.Ip -> initial?.ip?.joinToString(",").orEmpty()
                Control.Process -> initial?.process?.joinToString(",").orEmpty()
                Control.Port -> initial?.port.orEmpty()
                Control.Protocol -> initial?.protocol?.joinToString(",").orEmpty()
                else -> error("Not a text control")
            })
        }
    }
    var locked by rememberSaveable { mutableStateOf(initial?.locked == true) }
    var network by rememberSaveable { mutableStateOf(initial?.network.orEmpty()) }
    var outbound by rememberSaveable { mutableStateOf(initial?.outboundTag ?: AppConfig.TAG_PROXY) }
    val selectedNetwork = network.ifBlank { DefaultNetwork }

    fun text(control: Control) = inputs.getValue(control).text.toString()
    fun save() {
        val remarks = text(Control.Remarks)
        remarksError = remarks.isBlank()
        if (remarksError) {
            restoreTarget = Control.Remarks
            return
        }
        fun entries(control: Control) = text(control).parseTvRoutingEntries().takeIf { it.isNotEmpty() }
        onSave(RulesetItem(
            remarks = remarks, locked = locked, domain = resolveTvRoutingDomains(text(Control.Domain), initial?.domain),
            ip = entries(Control.Ip),
            process = if (canUseProcess) entries(Control.Process) else null,
            protocol = entries(Control.Protocol), port = text(Control.Port).nullIfBlank(), network = network.nullIfBlank(),
            outboundTag = outbound.trim().ifEmpty { AppConfig.TAG_PROXY }
        ))
    }
    @Composable
    fun barNavigation(control: Control) =
        track(control).dpadTopBarFocusNavigation(targets.getValue(control), toolbar.map(targets::getValue)) {
            targets.getValue(Control.Remarks).requestFocus()
        }

    Scaffold(topBar = {
        Column(Modifier.topBarTraversal().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    onBack, barNavigation(Control.Back), back, enabled = !busy,
                    contentDescription = stringResource(R.string.acc_back))
                Text(stringResource(R.string.routing_settings_rule_title), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvIconButton(painterResource(R.drawable.ic_fab_check), stringResource(R.string.routing_settings_save), ::save,
                    barNavigation(Control.Save), targets.getValue(Control.Save), enabled = !busy,
                    contentDescription = stringResource(R.string.acc_save))
                if (initial != null) {
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                        { modal = Modal.Delete }, barNavigation(Control.Delete), targets.getValue(Control.Delete),
                        enabled = !busy, contentDescription = stringResource(R.string.acc_delete))
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { padding ->
        val context = LocalContext.current
        val packageTitle = stringResource(R.string.routing_settings_process_select)
        val packages = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val selected = TvAppPickerActivity.getSelectedPackages(result.data)
                inputs.getValue(Control.Process).setTextAndPlaceCursorAtEnd(selected.joinToString(","))
            }
            restoreTarget = Control.Packages
        }
        val commaTip = stringResource(R.string.routing_settings_comma_tip)
        @Composable
        fun field(control: Control, label: Int, placeholder: String? = null, singleLine: Boolean = false) {
            TvFormTextField(
                stringResource(label), inputs.getValue(control), editors.getValue(control), track(control), fieldNavigation(control),
                enabled = !busy && (control != Control.Process || canUseProcess), placeholder = placeholder,
                singleLine = singleLine, isError = control == Control.Remarks && remarksError && text(Control.Remarks).isBlank(),
                announceValue = control != Control.Process
            )
        }

        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
                .padding(bottom = tvFormImeClearance()).verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            field(Control.Remarks, R.string.sub_setting_remarks, singleLine = true)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).then(track(Control.Locked)).then(fieldNavigation(Control.Locked))
                    .dpadFocusOutline(targets.getValue(Control.Locked))
                    .toggleable(locked, enabled = !busy, role = Role.Switch, onValueChange = { locked = it })
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.routing_settings_locked), Modifier.weight(1f))
                Switch(locked, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
            }
            Text(stringResource(R.string.routing_settings_tips), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
            field(Control.Domain, R.string.routing_settings_domain, commaTip)
            field(Control.Ip, R.string.routing_settings_ip, commaTip)
            field(Control.Process, R.string.routing_settings_process, commaTip)
            if (canUseProcess) {
                OutlinedButton(
                    onClick = { packages.launch(TvAppPickerActivity.createIntent(context, text(Control.Process).parseTvRoutingEntries())) },
                    modifier = Modifier.fillMaxWidth().then(track(Control.Packages)).then(fieldNavigation(Control.Packages))
                        .dpadVerticalFocusNavigation({ moveFromPackages(Control.Process) }, { moveFromPackages(Control.Port) })
                        .heightIn(min = 48.dp).dpadFocusOutline(targets.getValue(Control.Packages), cornerRadius = 24.dp),
                    shape = RoundedCornerShape(24.dp),
                    enabled = !busy
                ) { Text(packageTitle) }
            }
            field(Control.Port, R.string.routing_settings_port, singleLine = true)
            field(Control.Protocol, R.string.routing_settings_protocol, stringResource(R.string.routing_settings_protocol_tip))
            TvRoutingChoice(
                stringResource(R.string.routing_settings_network), selectedNetwork,
                track(Control.Network).then(fieldNavigation(Control.Network)), targets.getValue(Control.Network), enabled = !busy
            ) { modal = Modal.Network }
            TvRoutingChoice(
                stringResource(R.string.routing_settings_outbound_tag), outbound,
                track(Control.Outbound).then(fieldNavigation(Control.Outbound)), targets.getValue(Control.Outbound), enabled = !busy
            ) { modal = Modal.Outbound }
        }

        when (modal) {
            Modal.Network -> TvSettingsListDialog(
                stringResource(R.string.routing_settings_network), networkOptions, selectedNetwork,
                onDismiss = { closeDialog(Control.Network) }, onSelected = { network = it; closeDialog(Control.Network) }
            )
            Modal.Outbound -> TvSearchableOptionsDialog(
                stringResource(R.string.routing_settings_outbound_tag), outboundChoices, outbound,
                onChoose = { outbound = it; closeDialog(Control.Outbound) }, onDismiss = { closeDialog(Control.Outbound) }
            )
            Modal.Delete -> TvDeleteConfirmDialog(
                stringResource(R.string.confirm_delete_routing_rule), itemName = initial?.remarks,
                onConfirm = { modal = null; onDelete() }, onDismiss = { closeDialog(Control.Delete) }
            )
            null -> Unit
        }
    }
}

@Composable
private fun TvRoutingChoice(label: String, value: String, modifier: Modifier, target: FocusRequester, enabled: Boolean, onOpen: () -> Unit) {
    OutlinedButton(
        onClick = onOpen, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).dpadFocusOutline(target, cornerRadius = 24.dp).semantics { stateDescription = value },
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
        }
        Icon(painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null)
    }
}

internal fun String.parseTvRoutingEntries(): List<String> = split(',').map(String::trim).filter(String::isNotEmpty)

internal fun resolveTvRoutingDomains(text: String, original: List<String>?): List<String>? =
    // The displayed comma-separated text cannot distinguish a delimiter from a comma inside a saved regexp.
    if (text == original?.joinToString(",").orEmpty()) original else text.parseTvRoutingEntries().takeIf { it.isNotEmpty() }
