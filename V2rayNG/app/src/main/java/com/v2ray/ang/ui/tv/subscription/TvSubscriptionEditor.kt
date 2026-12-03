package com.v2ray.ang.ui.tv.subscription

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.extension.toLongEx
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvSearchableOptionsDialog
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.recordTvEditorState
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.tvFormImeClearance
import com.v2ray.ang.vm.SubscriptionEditError
import com.v2ray.ang.vm.invalidSettings

private enum class Control { Back, Save, Delete, Remarks, Url, UserAgent, Headers, Filter, Enable, AutoUpdate, Interval, Insecure, Entry, EntryClear, Exit, ExitClear }

private val textFields = listOf(Control.Remarks, Control.Url, Control.UserAgent, Control.Headers, Control.Filter, Control.Interval)
private val formOrder = listOf(Control.Remarks, Control.Url, Control.UserAgent, Control.Headers, Control.Filter, Control.Enable,
    Control.AutoUpdate, Control.Interval, Control.Insecure, Control.Entry, Control.Exit)

@Composable
internal fun TvSubscriptionEditor(
    initial: SubscriptionItem?, isExisting: Boolean, busy: Boolean, profiles: List<String>?,
    onBack: () -> Unit, onSave: (SubscriptionItem) -> Unit, onDelete: () -> Unit
) {
    val targets = remember { Control.entries.associateWith { FocusRequester() } }
    val back = targets.getValue(Control.Back)
    val toolbar = if (isExisting) listOf(Control.Back, Control.Save, Control.Delete) else listOf(Control.Back, Control.Save)
    val editors = textFields.associateWith { control -> key(control) { rememberTvTextFieldState(targets.getValue(control), restoreEditing = true) } }
    val savedFocus = rememberSaveable { mutableStateOf(Control.Back) }
    var focused by remember { mutableStateOf(savedFocus.value) }
    var restore by remember { mutableStateOf<Control?>(savedFocus.value) }
    var dialog by rememberSaveable { mutableStateOf<Control?>(null) }
    var validation by rememberSaveable { mutableStateOf<SubscriptionEditError?>(null) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    recordTvEditorState(focused, savedFocus, enabled = windowFocused && dialog == null && restore == null)

    fun track(control: Control) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && dialog == null) focused = control
    }

    fun navigation(control: Control): Modifier {
        val field = when (control) {
            Control.EntryClear -> Control.Entry
            Control.ExitClear -> Control.Exit
            else -> control
        }
        val index = formOrder.indexOf(field)
        return Modifier.focusProperties {
            start = if (field == control) back else targets.getValue(field)
            end = when (control) {
                Control.Entry -> targets.getValue(Control.EntryClear)
                Control.Exit -> targets.getValue(Control.ExitClear)
                else -> FocusRequester.Cancel
            }
            up = formOrder.getOrNull(index - 1)?.let(targets::getValue) ?: back
            down = formOrder.getOrNull(index + 1)?.let(targets::getValue) ?: FocusRequester.Cancel
        }
    }

    fun dismiss(control: Control) {
        restore = control
        dialog = null
    }

    LaunchedEffect(initial != null, windowFocused, dialog, restore) {
        val target = restore ?: return@LaunchedEffect
        if (!windowFocused || dialog != null) return@LaunchedEffect
        if (initial == null) {
            requestFocusWhenReady(back)
        } else {
            if (editors.values.none { it.isEditing }) requestFocusWhenReady(targets.getValue(target), back)
            restore = null
        }
    }
    BackHandler(enabled = busy && initial != null) {}

    val inputs = if (initial == null) emptyMap() else textFields.associateWith { control ->
        key(control) {
            rememberTextFieldState(when (control) {
                Control.Remarks -> initial.remarks.orEmpty()
                Control.Url -> initial.url.orEmpty()
                Control.UserAgent -> initial.userAgent.orEmpty()
                Control.Headers -> initial.requestHeaders.orEmpty()
                Control.Filter -> initial.filter.orEmpty()
                Control.Interval -> initial.updateInterval.toString()
                else -> error("Not a subscription text field")
            })
        }
    }
    var enabled by rememberSaveable(initial != null) { mutableStateOf(initial?.enabled ?: true) }
    var autoUpdate by rememberSaveable(initial != null) { mutableStateOf(initial?.autoUpdate ?: false) }
    var insecure by rememberSaveable(initial != null) { mutableStateOf(initial?.allowInsecureUrl ?: false) }
    var entry by rememberSaveable(initial != null) { mutableStateOf(initial?.prevProfile.orEmpty()) }
    var exit by rememberSaveable(initial != null) { mutableStateOf(initial?.nextProfile.orEmpty()) }

    fun text(control: Control) = inputs.getValue(control).text.toString()
    fun save() {
        val item = SubscriptionItem(
            remarks = text(Control.Remarks), url = text(Control.Url), userAgent = text(Control.UserAgent),
            requestHeaders = text(Control.Headers), filter = text(Control.Filter), enabled = enabled,
            autoUpdate = autoUpdate, updateInterval = text(Control.Interval).toLongEx(),
            allowInsecureUrl = insecure, prevProfile = entry, nextProfile = exit
        )
        validation = if (item.remarks.isBlank()) SubscriptionEditError.Remarks else item.invalidSettings()
        restore = when (validation) {
            SubscriptionEditError.Remarks -> Control.Remarks
            SubscriptionEditError.Url -> Control.Url
            SubscriptionEditError.Interval -> Control.Interval
            null -> null
        }
        if (validation == null) onSave(item)
    }

    @Composable
    fun bar(control: Control) = track(control).dpadTopBarFocusNavigation(targets.getValue(control), toolbar.map(targets::getValue)) {
        initial != null && targets.getValue(Control.Remarks).requestFocus()
    }

    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    { if (!busy || initial == null) onBack() }, bar(Control.Back), back, contentDescription = stringResource(R.string.acc_back))
                Text(stringResource(R.string.title_sub_setting), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (initial != null) {
                    TvIconButton(painterResource(R.drawable.ic_fab_check), stringResource(R.string.routing_settings_save),
                        ::save, bar(Control.Save), targets.getValue(Control.Save), enabled = !busy, contentDescription = stringResource(R.string.acc_save))
                    if (isExisting) {
                        TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                            { dialog = Control.Delete }, bar(Control.Delete), targets.getValue(Control.Delete), enabled = !busy,
                            contentDescription = stringResource(R.string.acc_delete))
                    }
                }
            }
            if (busy || initial == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { padding ->
        if (initial == null) return@Scaffold
        @Composable
        fun field(control: Control, label: Int, invalid: SubscriptionEditError? = null, hint: Int? = null,
            keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, announceValue: Boolean = true) {
            val showError = invalid != null && invalid == validation
            TvFormTextField(stringResource(label), inputs.getValue(control), editors.getValue(control), track(control), navigation(control),
                enabled = !busy, singleLine = singleLine, isError = showError, announceValue = announceValue,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard), supportingText = if (showError && hint != null) stringResource(hint) else null)
        }

        @Composable
        fun switch(control: Control, label: Int, checked: Boolean, change: (Boolean) -> Unit) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(track(control)).then(navigation(control))
                .dpadFocusOutline(targets.getValue(control)).toggleable(checked, enabled = !busy, role = Role.Switch, onValueChange = change)
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(label), Modifier.weight(1f))
                Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
            }
        }

        @Composable
        fun profile(control: Control, clear: Control, label: Int, hint: Int, value: String, onClear: () -> Unit) {
            val name = stringResource(label)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { dialog = control }, enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).then(track(control)).then(navigation(control))
                        .dpadFocusOutline(targets.getValue(control)).semantics { if (value.isNotEmpty()) stateDescription = value }
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(name, style = MaterialTheme.typography.labelMedium)
                        Text(value.ifEmpty { stringResource(R.string.sub_setting_pre_profile_tip) },
                            Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null)
                }
                val clearText = stringResource(R.string.action_clear)
                TvIconButton(painterResource(R.drawable.ic_delete_24dp), clearText, onClear, track(clear).then(navigation(clear)),
                    targets.getValue(clear), enabled = !busy, contentDescription = "$clearText, $name")
            }
        }

        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .padding(bottom = tvFormImeClearance()).verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            field(Control.Remarks, R.string.sub_setting_remarks, SubscriptionEditError.Remarks)
            field(Control.Url, R.string.sub_setting_url, SubscriptionEditError.Url, R.string.toast_invalid_url, KeyboardType.Uri, announceValue = false)
            field(Control.UserAgent, R.string.sub_setting_user_agent)
            field(Control.Headers, R.string.sub_setting_request_headers, singleLine = false, announceValue = false)
            field(Control.Filter, R.string.sub_setting_filter)
            switch(Control.Enable, R.string.sub_setting_enable, enabled) { enabled = it }
            switch(Control.AutoUpdate, R.string.sub_auto_update, autoUpdate) { autoUpdate = it }
            field(Control.Interval, R.string.title_pref_auto_update_interval, SubscriptionEditError.Interval,
                R.string.toast_invalid_update_interval, KeyboardType.Number)
            switch(Control.Insecure, R.string.sub_allow_insecure_url, insecure) { insecure = it }
            profile(Control.Entry, Control.EntryClear, R.string.sub_setting_pre_profile, R.string.sub_setting_entry_proxy_tip, entry) { entry = "" }
            profile(Control.Exit, Control.ExitClear, R.string.sub_setting_next_profile, R.string.sub_setting_exit_proxy_tip, exit) { exit = "" }
        }

        when (val active = dialog) {
            Control.Entry, Control.Exit -> {
                val isEntry = active == Control.Entry
                val title = stringResource(if (isEntry) R.string.sub_setting_pre_profile else R.string.sub_setting_next_profile)
                if (profiles != null) {
                    TvSearchableOptionsDialog(title, profiles, if (isEntry) entry else exit,
                        onChoose = { if (isEntry) entry = it else exit = it; dismiss(active) }, onDismiss = { dismiss(active) })
                } else {
                    val cancel = remember { FocusRequester() }
                    LaunchedEffect(cancel) { requestFocusWhenReady(cancel) }
                    AlertDialog(onDismissRequest = { dismiss(active) }, title = { Text(title) },
                        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }, confirmButton = {
                            TextButton({ dismiss(active) }, Modifier.dpadFocusOutline(cancel, 24.dp)) { Text(stringResource(R.string.action_cancel)) }
                        })
                }
            }
            Control.Delete -> TvDeleteConfirmDialog(stringResource(R.string.confirm_delete_subscription_group), itemName = initial.remarks,
                onConfirm = { dialog = null; onDelete() }, onDismiss = { dismiss(Control.Delete) })
            else -> Unit
        }
    }
}
