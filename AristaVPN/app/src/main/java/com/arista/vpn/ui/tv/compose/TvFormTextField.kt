package com.arista.vpn.ui.tv.compose

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.arista.vpn.R
import kotlinx.coroutines.flow.first

@Composable
internal fun tvFormImeClearance() =
    // Android 11 TV overlay IMEs may be visible without an inset. Remove the fallback when
    // supported TV keyboards consistently report their occupied height.
    if (tvImeVisible() && WindowInsets.ime.getBottom(LocalDensity.current) == 0) 240.dp else 0.dp

@Composable
internal fun TvFormTextField(
    label: String,
    input: TextFieldState,
    editor: TvTextFieldState,
    modifier: Modifier = Modifier,
    passiveModifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    singleLine: Boolean = false,
    isError: Boolean = false,
    announceValue: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    supportingText: String? = null
) {
    val editing = editor.isEditing && enabled
    var resumingEditor by remember { mutableStateOf(editing) }
    val savedSelection = rememberSaveable(stateSaver = TvEditorSelectionSaver) { mutableStateOf(input.selection) }
    var handoff by remember(editing) {
        mutableStateOf(if (editing) ImeHandoff(input.text.toString(), savedSelection.value) else null)
    }
    var attachingIme by remember(editing) { mutableStateOf(editing) }
    val preserveRestoredCaret = remember(editing) {
        InputTransformation {
            val before = handoff ?: return@InputTransformation
            val textChanged = changes.changeCount != 0
            // Gboard on Android 11 can request the end position while the restored IME
            // is still attaching. Stop guarding this command once the handoff settles.
            if (!textChanged && attachingIme && selection.collapsed && selection.start == before.text.length &&
                originalText.contentEquals(before.text) && selection != before.selection
            ) {
                selection = before.selection
                return@InputTransformation
            }
            // On Android 11, Leanback can clear and recommit the original buffer in two
            // separate IME commands after recreation. Restore selection only when that
            // exact text returns. Remove when supported TV IMEs no longer replay it.
            if (textChanged && length == 0 && originalText.contentEquals(before.text)) return@InputTransformation
            if (textChanged && originalText.isEmpty() && asCharSequence().contentEquals(before.text)) selection = before.selection
            if (textChanged || selection != originalSelection) handoff = null
        }
    }

    recordTvEditorState(input.selection, savedSelection, enabled = handoff == null)
    LaunchedEffect(enabled) { if (!enabled && editor.isEditing) editor.finishEditing() }
    LaunchedEffect(editing) {
        if (!editing) resumingEditor = false
        val initial = handoff ?: return@LaunchedEffect
        if (input.selection != initial.selection) input.edit { selection = initial.selection }
        snapshotFlow { editor.imeWasVisible }.first { it }
        restoreTvImeSelection(input) { handoff }
        attachingIme = false
        if (!resumingEditor) handoff = null
    }

    val invalid = if (isError) supportingText ?: stringResource(R.string.acc_invalid_field_value) else null
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            state = input,
            inputTransformation = if (resumingEditor) preserveRestoredCaret else null,
            modifier = Modifier.fillMaxWidth()
                .then(if (editing) modifier else Modifier.clearAndSetSemantics {})
                .bringIntoViewRequester(editor.bringIntoViewRequester)
                .onSizeChanged { editor.measuredSize = it }
                .tvTextFieldEditorFocus(editor)
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && !KeyEvent.isModifierKey(it.nativeKeyEvent.keyCode)) {
                        handoff = null
                    }
                    false
                },
            enabled = enabled,
            readOnly = !editing,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            supportingText = supportingText?.let { { Text(it) } },
            keyboardOptions = keyboardOptions,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
            isError = isError,
            shape = RoundedCornerShape(12.dp),
            // The passive target shares focus interactions with the field. Let the field draw
            // the tint behind its text rather than painting it on the overlaid click target.
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = if (editing) Color.Transparent else MaterialTheme.colorScheme.primaryContainer
            ),
            interactionSource = editor.interactionSource
        )
        if (!editing) {
            Box(
                Modifier.matchParentSize().then(modifier).then(passiveModifier)
                    .focusRequester(editor.passiveFocusRequester)
                    .semantics {
                        contentDescription = label
                        if (announceValue && input.text.isNotBlank()) stateDescription = input.text.toString()
                        if (invalid != null) error(invalid)
                    }
                    .clickable(
                        interactionSource = editor.interactionSource, indication = null, enabled = enabled,
                        role = Role.Button, onClick = editor::beginEditing
                    )
            )
        }
    }
}
