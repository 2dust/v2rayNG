package com.v2ray.ang.ui.tv.subscription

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.vm.SubscriptionUpdateOption

@Composable
internal fun TvSubscriptionUpdateDialog(
    options: Set<SubscriptionUpdateOption>, onChange: (SubscriptionUpdateOption, Boolean) -> Unit,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    val cancel = remember { FocusRequester() }
    val ok = remember { FocusRequester() }
    val rows = remember { SubscriptionUpdateOption.entries.associateWith { FocusRequester() } }
    val buttons = remember { listOf(cancel, ok) }
    val activeRows = if (SubscriptionUpdateOption.Test in options) SubscriptionUpdateOption.entries
        else listOf(SubscriptionUpdateOption.Update, SubscriptionUpdateOption.Test)
    LaunchedEffect(cancel) { requestFocusWhenReady(cancel) }

    @Composable
    fun dialogButton(target: FocusRequester) = Modifier.dpadOrderedFocusNavigation(target, buttons)
        .dpadVerticalFocusNavigation({ rows.getValue(activeRows.last()).requestFocus() }, { true })

    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.title_sub_update)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (option in SubscriptionUpdateOption.entries) {
                val (label, summary) = when (option) {
                    SubscriptionUpdateOption.Update -> R.string.title_sub_update to null
                    SubscriptionUpdateOption.Test -> R.string.title_pref_auto_test_after_update_subscription to R.string.summary_pref_auto_test_after_update_subscription
                    SubscriptionUpdateOption.RemoveInvalid -> R.string.title_pref_auto_remove_invalid_after_test to R.string.summary_pref_auto_remove_invalid_after_test
                    SubscriptionUpdateOption.Sort -> R.string.title_pref_auto_sort_after_test to R.string.summary_pref_auto_sort_after_test
                }
                val enabled = option in activeRows
                val index = activeRows.indexOf(option)
                val checked = option in options
                Row(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f)
                    .dpadVerticalFocusNavigation(
                        { activeRows.getOrNull(index - 1)?.let { rows.getValue(it).requestFocus() } ?: true },
                        { activeRows.getOrNull(index + 1)?.let { rows.getValue(it).requestFocus() } ?: cancel.requestFocus() }
                    ).dpadFocusOutline(rows.getValue(option))
                    .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = { onChange(option, it) })
                    .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(label))
                        summary?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                    }
                    Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f))
                }
            }
        }
    }, confirmButton = {
        TvDialogButton(stringResource(R.string.action_ok), onConfirm, dialogButton(ok), focusRequester = ok)
    }, dismissButton = {
        TvDialogButton(stringResource(R.string.action_cancel), onDismiss, dialogButton(cancel), focusRequester = cancel)
    })
}
