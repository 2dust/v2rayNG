package com.v2ray.ang.ui.tv.server

import androidx.annotation.ArrayRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvTextFieldState
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.settings.TvSettingsListDialog

/** Only visible fields register an editor. A transport change can replace several controls. */
internal class TvOutboundFields(initialFocus: Int, initialDialog: Int?) {
    private val targets = mutableMapOf<Int, FocusRequester>()
    private val editors = mutableMapOf<Int, TvTextFieldState>()
    val isEditing get() = editors.values.any { it.isEditing }
    var focused by mutableStateOf(initialFocus)
    var restore by mutableStateOf<Int?>(initialFocus)
    var invalid by mutableStateOf<Int?>(null)
    var dialog by mutableStateOf(initialDialog)

    fun target(label: Int) = targets.getOrPut(label, ::FocusRequester)
    fun track(label: Int) = Modifier.onFocusChanged { if (it.isFocused) focused = label }
    private fun navigation(label: Int) = Modifier.focusProperties {
        start = target(R.string.action_back)
        end = FocusRequester.Cancel
        if (label == R.string.server_lab_remarks) up = target(R.string.action_back)
    }

    @Composable
    fun Input(
        label: Int, input: TextFieldState, numeric: Boolean = false, announceValue: Boolean = true,
        multiline: Boolean = false, supportingText: String? = null
    ) = key(label) {
        val editor = rememberTvTextFieldState(target(label), restoreEditing = true)
        DisposableEffect(editor) {
            editors[label] = editor
            onDispose { editors.remove(label) }
        }
        if (invalid == label && editor.isEditing) LaunchedEffect(input) { invalid = null }
        TvFormTextField(
            stringResource(label), input, editor, track(label), navigation(label),
            singleLine = !multiline, isError = invalid == label, announceValue = announceValue,
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            supportingText = supportingText
        )
    }

    @Composable
    fun Choice(label: Int, value: String, @ArrayRes options: Int, onChoice: (String) -> Unit) =
        Choice(label, value, stringArrayResource(options).toList(), onChoice)

    @Composable
    fun Choice(label: Int, value: String, options: List<String>, onChoice: (String) -> Unit) {
        Action(label, value) { dialog = label }
        if (dialog == label) {
            fun close() { dialog = null; restore = label }
            val clear = stringResource(R.string.action_clear)
            TvSettingsListDialog(stringResource(label), options.map { it.ifBlank { clear } to it }, value, ::close) {
                onChoice(it)
                close()
            }
        }
    }

    @Composable
    fun Toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).then(track(label)).then(navigation(label))
                .dpadFocusOutline(target(label)).toggleable(checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(label), Modifier.weight(1f))
            Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
        }
    }

    @Composable
    fun Action(label: Int, value: String? = null, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).then(track(label)).then(navigation(label))
                .dpadFocusOutline(target(label)).dpadClickable(onClick).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(label), Modifier.weight(1f))
            if (value != null) {
                Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null)
            }
        }
    }
}
