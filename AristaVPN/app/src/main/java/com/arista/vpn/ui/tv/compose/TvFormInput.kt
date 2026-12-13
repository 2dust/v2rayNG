package com.arista.vpn.ui.tv.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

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

    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            state = input,
            inputTransformation = inputTransformation,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (editing) modifier else Modifier.clearAndSetSemantics {})
                .bringIntoViewRequester(editor.bringIntoViewRequester)
                .onSizeChanged { editor.measuredSize = it }
                .tvTextFieldEditorFocus(editor),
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
                Modifier
                    .matchParentSize()
                    .then(modifier)
                    .then(passiveModifier)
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
