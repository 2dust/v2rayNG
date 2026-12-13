package com.arista.vpn.ui.tv.compose

import android.content.res.Configuration
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

private val TvImeBottomClearance = 32.dp
private const val TvImeLayoutSettlingFrames = 3

internal enum class TvTextFieldRecoveryAction { None, FinishEditing, MaintainEditor, RequestEditorFocus }

internal fun tvTextFieldRecoveryAction(
    isEditing: Boolean,
    editorHasFocus: Boolean,
    imeWasVisible: Boolean,
    isImeVisible: Boolean
): TvTextFieldRecoveryAction = when {
    isEditing && editorHasFocus && imeWasVisible && !isImeVisible -> TvTextFieldRecoveryAction.FinishEditing
    isEditing && editorHasFocus -> TvTextFieldRecoveryAction.MaintainEditor
    isEditing -> TvTextFieldRecoveryAction.RequestEditorFocus
    else -> TvTextFieldRecoveryAction.None
}

/**
 * Owns the handoff between the passive TV search focus target and the IME editor.
 */
internal class TvTextFieldState(val passiveFocusRequester: FocusRequester, private val hideKeyboard: () -> Unit) {
    val editorFocusRequester = FocusRequester()
    val interactionSource = MutableInteractionSource()
    val bringIntoViewRequester = BringIntoViewRequester()

    var isEditing by mutableStateOf(false)
        private set
    internal var editorHasFocus by mutableStateOf(false)
    internal var imeWasVisible by mutableStateOf(false)
    internal var restorePassiveFocus by mutableStateOf(false)
    internal var measuredSize by mutableStateOf(IntSize.Zero)

    fun beginEditing() {
        editorHasFocus = false
        imeWasVisible = false
        restorePassiveFocus = false
        isEditing = true
    }

    fun finishEditing(restoreFocus: Boolean = false) {
        val wasEditing = isEditing || editorHasFocus
        isEditing = false
        editorHasFocus = false
        imeWasVisible = false
        restorePassiveFocus = restoreFocus && !passiveFocusRequester.requestFocus()
        if (wasEditing) hideKeyboard()
    }

    internal fun onEditorFocusChanged(isFocused: Boolean) {
        if (isFocused) {
            editorHasFocus = true
        } else if (editorHasFocus) {
            finishEditing()
        }
    }

    internal suspend fun bringEditorAboveIme(bottomClearancePx: Float) {
        val size = measuredSize
        val bounds = if (size == IntSize.Zero) {
            null
        } else {
            Rect(0f, 0f, size.width.toFloat(), size.height + bottomClearancePx)
        }
        bringIntoViewRequester.bringIntoView(bounds)
    }
}

/**
 * Android TV overlay keyboards can report visibility with no occupied inset.
 * Reevaluate the opt-in when WindowInsets.isImeVisible becomes stable.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun tvImeVisible(): Boolean = WindowInsets.isImeVisible

@Composable
internal fun rememberTvTextFieldState(passiveFocusRequester: FocusRequester, restoreEditing: Boolean = false): TvTextFieldState {
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeBottomClearancePx = with(density) { TvImeBottomClearance.toPx() }
    val currentKeyboardController = rememberUpdatedState(keyboardController)
    val savedEditing = if (restoreEditing) rememberSaveable { mutableStateOf(false) } else null
    val state = remember(passiveFocusRequester) {
        TvTextFieldState(
            passiveFocusRequester = passiveFocusRequester,
            hideKeyboard = { currentKeyboardController.value?.hide() }
        ).apply { if (savedEditing?.value == true) beginEditing() }
    }
    if (savedEditing != null) recordTvEditorState(state.isEditing, savedEditing)
    val isImeVisible = tvImeVisible()

    /*
     * AOSP TV's overlay IME can report visibility before the layout settles. Wait before using
     * the editor bounds so bring-into-view does not oscillate. Remove this delay when supported
     * TV IMEs report final bounds in the visibility frame.
    */
    LaunchedEffect(state.isEditing, state.editorHasFocus, isImeVisible, state.measuredSize) {
        when (tvTextFieldRecoveryAction(state.isEditing, state.editorHasFocus, state.imeWasVisible, isImeVisible)) {
            TvTextFieldRecoveryAction.FinishEditing -> state.finishEditing(restoreFocus = true)
            TvTextFieldRecoveryAction.MaintainEditor -> {
                if (isImeVisible) {
                    state.imeWasVisible = true
                    repeat(TvImeLayoutSettlingFrames) { withFrameNanos { } }
                    state.bringEditorAboveIme(imeBottomClearancePx)
                } else {
                    keyboardController?.show()
                }
            }

            TvTextFieldRecoveryAction.RequestEditorFocus -> state.editorFocusRequester.requestFocus()
            TvTextFieldRecoveryAction.None -> Unit
        }
    }
    LaunchedEffect(state.isEditing, state.restorePassiveFocus) {
        if (!state.isEditing && state.restorePassiveFocus) {
            state.passiveFocusRequester.requestFocus()
            state.restorePassiveFocus = false
        }
    }
    return state
}

@Composable
internal fun <T> recordTvEditorState(value: T, saved: MutableState<T>, enabled: Boolean = true) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resources = LocalContext.current.applicationContext.resources
    val config = remember { Configuration(resources.configuration) }
    SideEffect {
        if (enabled && lifecycle.currentState == Lifecycle.State.RESUMED && config == resources.configuration) saved.value = value
    }
}

internal data class ImeHandoff(val text: String, val selection: TextRange)

internal val TvEditorSelectionSaver = listSaver<TextRange, Int>({ listOf(it.start, it.end) }, { TextRange(it[0], it[1]) })

internal suspend fun restoreTvImeSelection(state: TextFieldState, handoff: () -> ImeHandoff?) {
    // Gboard TV and Android 11 Leanback IME may rewrite selection during input
    // attachment. Wait for layout to settle, then restore once if nothing was typed.
    // Remove this correction when supported keyboards honor initial selection.
    repeat(3) { withFrameNanos { } }
    handoff()?.let { before ->
        if (state.text.contentEquals(before.text) && state.selection != before.selection) {
            state.edit { selection = before.selection }
        }
    }
}

@Composable
internal fun Modifier.tvSearchFieldFocus(
    state: TvTextFieldState,
    focusOrder: List<FocusRequester>,
    onMoveDown: () -> Boolean
): Modifier {
    return bringIntoViewRequester(state.bringIntoViewRequester)
        .onSizeChanged { state.measuredSize = it }
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                event.key.isDpadActivationKey() && !state.isEditing -> {
                    state.beginEditing()
                    true
                }

                event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                    state.finishEditing()
                    event.key == Key.DirectionUp || onMoveDown()
                }

                else -> false
            }
        }
        .dpadOrderedFocusNavigation(state.passiveFocusRequester, focusOrder)
        .focusRequester(state.passiveFocusRequester)
        .focusable(interactionSource = state.interactionSource)
}

internal fun Modifier.tvTextFieldEditorFocus(state: TvTextFieldState): Modifier {
    return focusRequester(state.editorFocusRequester)
        .focusProperties { canFocus = state.isEditing }
        .onFocusChanged { state.onEditorFocusChanged(it.isFocused) }
}
