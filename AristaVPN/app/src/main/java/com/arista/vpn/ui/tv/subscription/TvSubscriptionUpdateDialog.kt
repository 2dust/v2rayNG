package com.arista.vpn.ui.tv.subscription

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.SubscriptionCache
import com.arista.vpn.handler.MmkvManager
import com.arista.vpn.ui.tv.compose.TvDialogButton
import com.arista.vpn.ui.tv.compose.dpadFocusOutline
import com.arista.vpn.ui.tv.compose.dpadOrderedFocusNavigation
import com.arista.vpn.ui.tv.compose.dpadVerticalFocusNavigation
import com.arista.vpn.ui.tv.compose.rememberDpadFocusTargets
import com.arista.vpn.ui.tv.compose.requestFocusWhenReady
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// OK reads the persisted options after all preceding switch changes have been written.
internal val tvSubscriptionUpdateIo = Dispatchers.IO.limitedParallelism(1)

private enum class UpdateOption(val setting: String, @StringRes val label: Int, @StringRes val summary: Int? = null) {
    Update(AppConfig.PREF_UPDATE_SUBSCRIPTION, R.string.title_sub_update),
    Test(AppConfig.PREF_AUTO_TEST_AFTER_UPDATE_SUBSCRIPTION, R.string.title_pref_auto_test_after_update_subscription,
        R.string.summary_pref_auto_test_after_update_subscription),
    RemoveInvalid(AppConfig.PREF_AUTO_REMOVE_INVALID_AFTER_TEST, R.string.title_pref_auto_remove_invalid_after_test,
        R.string.summary_pref_auto_remove_invalid_after_test),
    Sort(AppConfig.PREF_AUTO_SORT_AFTER_TEST, R.string.title_pref_auto_sort_after_test, R.string.summary_pref_auto_sort_after_test)
}

@Composable
internal fun TvSubscriptionUpdateDialog(
    getUpdatableSubscriptions: () -> List<SubscriptionCache>,
    onChange: (String, Boolean) -> Unit,
    onConfirm: (List<String>) -> Unit, onDismiss: () -> Unit
) {
    val cancel = remember { FocusRequester() }
    val ok = remember { FocusRequester() }
    var subscriptions by remember { mutableStateOf(emptyList<SubscriptionCache>()) }
    var selectedIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var selected by rememberSaveable { mutableStateOf<List<UpdateOption>?>(null) }
    LaunchedEffect(Unit) {
        val (eligible, options) = withContext(tvSubscriptionUpdateIo) {
            getUpdatableSubscriptions() to UpdateOption.entries.filter { MmkvManager.decodeSettingsBool(it.setting, false) }
        }
        if (selected == null) selected = options
        if (selectedIds == null) selectedIds = eligible.map { it.guid }
        subscriptions = eligible
    }
    val options = selected.orEmpty()
    val activeOptions = if (selected == null) emptyList() else if (UpdateOption.Test in options) UpdateOption.entries
        else listOf(UpdateOption.Update, UpdateOption.Test)
    val ids = selectedIds.orEmpty()
    val selectedSubscriptions = subscriptions.map { it.guid }.filter { it in ids }
    val canConfirm = selectedSubscriptions.isNotEmpty()
    val buttons = if (canConfirm) listOf(cancel, ok) else listOf(cancel)
    val activeRows: List<Any> = subscriptions.map { it.guid } + activeOptions
    val rows = rememberDpadFocusTargets(activeRows) { FocusRequester() }
    LaunchedEffect(cancel) { requestFocusWhenReady(cancel) }

    @Composable
    fun choice(id: Any, label: String, summary: String? = null, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
        val target = rows[id]
        val index = activeRows.indexOf(id)
        Row(Modifier.fillMaxWidth().alpha(if (target != null) 1f else 0.45f)
            .dpadVerticalFocusNavigation(
                { activeRows.getOrNull(index - 1)?.let { rows.getValue(it).requestFocus() } ?: true },
                { activeRows.getOrNull(index + 1)?.let { rows.getValue(it).requestFocus() } ?: cancel.requestFocus() }
            ).dpadFocusOutline(target)
            .toggleable(checked, enabled = target != null, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label)
                summary?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f), enabled = target != null)
        }
    }

    @Composable
    fun dialogButton(target: FocusRequester) = Modifier.dpadOrderedFocusNavigation(target, buttons)
        .dpadVerticalFocusNavigation({ activeRows.lastOrNull()?.let { rows.getValue(it).requestFocus() } ?: true }, { true })

    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.title_sub_update_more)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for ((id, subscription) in subscriptions) key(id) {
                choice(id, subscription.remarks.ifEmpty { subscription.url }, checked = id in ids) {
                    selectedIds = if (it) ids + id else ids - id
                }
            }
            if (subscriptions.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            for (option in UpdateOption.entries) key(option) {
                choice(option, stringResource(option.label), option.summary?.let { stringResource(it) }, option in options) {
                    selected = if (it) options + option else options - option
                    onChange(option.setting, it)
                }
            }
        }
    }, confirmButton = {
        TvDialogButton(stringResource(R.string.action_ok), { onConfirm(selectedSubscriptions) },
            dialogButton(ok), focusRequester = ok, enabled = canConfirm)
    }, dismissButton = {
        TvDialogButton(stringResource(R.string.action_cancel), onDismiss, dialogButton(cancel), focusRequester = cancel)
    })
}
