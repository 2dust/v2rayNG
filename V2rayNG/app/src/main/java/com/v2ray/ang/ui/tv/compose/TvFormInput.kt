package com.v2ray.ang.ui.tv.compose

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

private val CaretSaver = listSaver<TextRange, Int>({ listOf(it.start, it.end) }, { TextRange(it[0], it[1]) })

/** Keeps the same outlined field in place as focus hands off from the D-pad to the IME. */
@Composable
internal fun TvFormInput(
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
    supportingText: String? = null,
    errorDescription: String? = null,
    inputTransformation: InputTransformation? = null
) {
    val editing = editor.isEditing && enabled
    val invalid = if (isError) supportingText ?: errorDescription else null
    LaunchedEffect(enabled) { if (!enabled && editor.isEditing) editor.finishEditing() }

    val savedCaret = if (editor.restoreEditing) rememberSaveable(stateSaver = CaretSaver) { mutableStateOf(input.selection) } else null
    var handoff by remember(input, editor) {
        mutableStateOf(if (editing && savedCaret != null) input.text.toString() to savedCaret.value else null)
    }
    var attachingIme by remember(input, editor) { mutableStateOf(handoff != null) }
    if (savedCaret != null) recordTvEditorState(input.selection, savedCaret, enabled = handoff == null)
    LaunchedEffect(editing) { if (!editing) handoff = null }
    LaunchedEffect(input, editor) {
        val (_, caret) = handoff ?: return@LaunchedEffect
        if (input.selection != caret) input.edit { selection = caret }
        snapshotFlow { editor.imeWasVisible || !editor.isEditing }.first { it }
        repeat(3) { withFrameNanos { } }
        handoff?.let { (text, savedSelection) ->
            if (editor.isEditing && input.text.contentEquals(text) && input.selection != savedSelection) {
                input.edit { selection = savedSelection }
            }
        }
        attachingIme = false
    }
    val restoredInputTransformation = remember(inputTransformation) {
        val preserveCaret = InputTransformation {
            val (text, caret) = handoff ?: return@InputTransformation
            // Android 11 TV IMEs can set the caret to end or clear and replay the buffer
            // on reattachment. Remove this when restored selection is honored by supported IMEs.
            val changed = changes.changeCount != 0
            if (!changed && attachingIme && selection == TextRange(text.length) && originalText.contentEquals(text)) {
                selection = caret
                return@InputTransformation
            }
            if (changed && length == 0 && originalText.contentEquals(text)) return@InputTransformation
            if (changed && originalText.isEmpty() && asCharSequence().contentEquals(text)) selection = caret
            if (changed || selection != originalSelection) handoff = null
        }
        inputTransformation?.then(preserveCaret) ?: preserveCaret
    }

    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            state = input,
            inputTransformation = if (handoff == null) inputTransformation else restoredInputTransformation,
            modifier = Modifier.fillMaxWidth().then(if (editing) modifier else Modifier.clearAndSetSemantics {})
                .bringIntoViewRequester(editor.bringIntoViewRequester)
                .onSizeChanged { editor.measuredSize = it }.tvTextFieldEditorFocus(editor)
                .then(if (handoff != null) Modifier.onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && !KeyEvent.isModifierKey(it.nativeKeyEvent.keyCode)) handoff = null
                    false
                } else Modifier),
            enabled = enabled,
            readOnly = !editing,
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            supportingText = supportingText?.let { { Text(it) } },
            keyboardOptions = keyboardOptions,
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
            isError = isError,
            shape = RoundedCornerShape(12.dp),
            // Both focus targets share interactions so the field draws the tint behind the text.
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
