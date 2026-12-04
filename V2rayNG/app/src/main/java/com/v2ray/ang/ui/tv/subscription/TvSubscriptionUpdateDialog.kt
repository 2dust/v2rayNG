package com.v2ray.ang.ui.tv.subscription

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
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
    onChange: (String, Boolean) -> Unit,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    val cancel = remember { FocusRequester() }
    val ok = remember { FocusRequester() }
    val rows = remember { UpdateOption.entries.associateWith { FocusRequester() } }
    val buttons = remember { listOf(cancel, ok) }
    var selected by rememberSaveable { mutableStateOf<List<UpdateOption>?>(null) }
    LaunchedEffect(Unit) {
        if (selected == null) {
            selected = withContext(tvSubscriptionUpdateIo) {
                UpdateOption.entries.filter { MmkvManager.decodeSettingsBool(it.setting, false) }
            }
        }
    }
    val options = selected.orEmpty()
    val activeRows = if (selected == null) emptyList() else if (UpdateOption.Test in options) UpdateOption.entries
        else listOf(UpdateOption.Update, UpdateOption.Test)
    LaunchedEffect(cancel) { requestFocusWhenReady(cancel) }

    @Composable
    fun dialogButton(target: FocusRequester) = Modifier.dpadOrderedFocusNavigation(target, buttons)
        .dpadVerticalFocusNavigation({ activeRows.lastOrNull()?.let { rows.getValue(it).requestFocus() } ?: true }, { true })

    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.title_sub_update)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (option in UpdateOption.entries) {
                val enabled = option in activeRows
                val index = activeRows.indexOf(option)
                val checked = option in options
                Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)
                    .dpadVerticalFocusNavigation(
                        { activeRows.getOrNull(index - 1)?.let { rows.getValue(it).requestFocus() } ?: true },
                        { activeRows.getOrNull(index + 1)?.let { rows.getValue(it).requestFocus() } ?: cancel.requestFocus() }
                    ).dpadFocusOutline(rows.getValue(option))
                    .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = {
                        selected = if (it) options + option else options - option
                        onChange(option.setting, it)
                    })
                    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(option.label))
                        option.summary?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                    }
                    Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f))
                }
            }
        }
    }, confirmButton = {
        TvDialogButton(stringResource(R.string.action_ok), { if (selected != null) onConfirm() },
            dialogButton(ok), focusRequester = ok)
    }, dismissButton = {
        TvDialogButton(stringResource(R.string.action_cancel), onDismiss, dialogButton(cancel), focusRequester = cancel)
    })
}
