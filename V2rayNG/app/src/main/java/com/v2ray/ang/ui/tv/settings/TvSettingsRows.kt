package com.v2ray.ang.ui.tv.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady

internal class TvSettingsRows(private val back: FocusRequester, private val onRowFocused: (Int?) -> Unit) {
    private val restorableRows = mutableMapOf<Int, FocusRequester>()

    fun focusTarget(key: Int?): FocusRequester? = restorableRows[key]

    @Composable
    private fun rowFocus(origin: FocusRequester? = null, key: Int? = null): Modifier =
        Modifier
            .onFocusChanged { if (it.isFocused) onRowFocused(key) }
            .focusProperties { start = back }
            .dpadFocusOutline(focusRequester = origin)

    @Composable
    fun GroupHeader(title: String, expanded: Boolean, onExpandedChange: (Boolean) -> Unit) {
        val groupState = stringResource(
            if (expanded) R.string.settings_group_expanded else R.string.settings_group_collapsed
        )
        val modifier = rowFocus()
            .semantics { stateDescription = groupState }
            .clickable(role = Role.Button) { onExpandedChange(!expanded) }
        SettingsRow(title, null, true, modifier) {
            Icon(
                painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null,
                modifier = Modifier
                    .size(24.dp)
                    .rotate(if (expanded) 180f else 0f),
                tint = MaterialTheme.colorScheme.secondary
            )
        }
    }

    @Composable
    fun SwitchRow(title: String, summary: String? = null, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
        SettingsRow(title, summary, enabled, rowFocus().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)) {
            Switch(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier
                .scale(0.65f)
                .clearAndSetSemantics {})
        }
    }

    @Composable
    fun EditRow(
        title: String, value: String, onValueChanged: (String) -> Unit, enabled: Boolean = true,
        isPassword: Boolean = false, keyboardNumber: Boolean = false
    ) {
        val summary = if (isPassword && value.isNotEmpty()) "••••••" else value
        DialogRow(title, summary, enabled) { close ->
            TvSettingsEditDialog(title, value, isPassword, keyboardNumber, close) {
                close()
                onValueChanged(it)
            }
        }
    }

    @Composable
    fun ListRow(
        @StringRes titleRes: Int, entries: List<String>, values: List<String>, selectedValue: String,
        onSelected: (String) -> Unit, enabled: Boolean = true
    ) {
        val title = stringResource(titleRes)
        // These two choices can recreate the activity.
        val focusKey = titleRes.takeIf { it == R.string.title_language || it == R.string.title_pref_ui_mode_night }
        val options = remember(entries, values) { entries.zip(values) }
        val selected = options.find { it.second == selectedValue } ?: options.firstOrNull()
        DialogRow(title, selected?.first, enabled, focusKey) { close ->
            TvSettingsListDialog(title, options, selected?.second, close) {
                close()
                onSelected(it)
            }
        }
    }

    @Composable
    fun MenuRow(title: String, onClick: () -> Unit, subtitle: String? = null) {
        SettingsRow(title, subtitle, true, rowFocus().clickable(role = Role.Button, onClick = onClick))
    }

    @Composable
    private fun DialogRow(
        title: String, summary: String?, enabled: Boolean, focusKey: Int? = null,
        dialog: @Composable (close: () -> Unit) -> Unit
    ) {
        var open by remember { mutableStateOf(false) }
        var returning by remember { mutableStateOf(false) }
        val origin = remember { FocusRequester() }
        if (focusKey != null && enabled) {
            DisposableEffect(focusKey, origin) {
                restorableRows[focusKey] = origin
                onDispose { restorableRows.remove(focusKey) }
            }
        }
        SettingsRow(title, summary, enabled, rowFocus(origin, focusKey).clickable(enabled = enabled, role = Role.Button) { open = true })
        if (open) dialog { open = false; returning = true }
        if (returning) {
            LaunchedEffect(origin) {
                requestFocusWhenReady(origin, back)
                returning = false
            }
        }
    }
}

@Composable
private fun SettingsRow(title: String, summary: String?, enabled: Boolean, modifier: Modifier, trailing: @Composable (() -> Unit)? = null) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha), style = MaterialTheme.typography.bodyLarge)
            if (!summary.isNullOrEmpty()) Text(
                summary, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        trailing?.invoke()
    }
}
