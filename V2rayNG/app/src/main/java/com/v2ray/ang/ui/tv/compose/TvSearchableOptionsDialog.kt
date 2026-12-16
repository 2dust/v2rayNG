package com.v2ray.ang.ui.tv.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.v2ray.ang.R

@Composable
internal fun TvSearchableOptionsDialog(title: String, choices: List<String>, selected: String, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    val search = remember { FocusRequester() }
    val clear = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val query = rememberTextFieldState()
    val searchEditor = rememberTvTextFieldState(search, restoreEditing = true)
    val input = query.text.toString()
    val options = remember(choices, selected) {
        if (selected.isBlank() || selected in choices) choices else listOf(selected) + choices
    }
    val visible = remember(options, input) { options.filter { it.contains(input.trim(), ignoreCase = true) } }
    val targets = rememberDpadFocusTargets(visible) { FocusRequester() }
    var lastChoice by rememberSaveable { mutableStateOf<String?>(selected.takeIf { it in options } ?: options.firstOrNull()) }
    val initial = remember { lastChoice }
    val list = rememberLazyListState(visible.indexOf(initial).coerceAtLeast(0))
    val focusRows = remember(visible, targets) { visible.map { listOf(targets.getValue(it)) } }
    val request = rememberLazyDpadFocus(focusRows) { list.scrollToItem(it) }
    fun focusChoice(index: Int): Boolean = visible.getOrNull(index)?.let(targets::get)?.let(request) == true

    LaunchedEffect(Unit) {
        if (!searchEditor.isEditing && targets[initial]?.let(request) != true) requestFocusWhenReady(search)
    }

    val searchNavigation = Modifier.dpadVerticalFocusNavigation({ false }, { focusChoice(0) || cancel.requestFocus() })
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        modifier = Modifier.padding(horizontal = 48.dp, vertical = 12.dp).widthIn(max = 720.dp).fillMaxWidth()
            .imePadding().padding(bottom = tvFormImeClearance()),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        TvFormTextField(
                            stringResource(R.string.menu_item_search), query, searchEditor,
                            modifier = Modifier.onFocusChanged { if (it.isFocused) lastChoice = null },
                            passiveModifier = searchNavigation.focusProperties {
                                end = if (input.isNotEmpty()) clear else FocusRequester.Cancel
                            },
                            singleLine = true
                        )
                    }
                    if (input.isNotEmpty()) {
                        TvIconButton(
                            painterResource(android.R.drawable.ic_menu_close_clear_cancel), stringResource(R.string.action_clear),
                            { query.clearText(); search.requestFocus() },
                            modifier = searchNavigation.focusProperties { start = search },
                            focusRequester = clear
                        )
                    }
                }
                LazyColumn(state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    itemsIndexed(visible, key = { _, item -> item }) { index, item ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .focusProperties { start = search }
                                .onFocusChanged { if (it.isFocused) lastChoice = item }
                                .dpadVerticalFocusNavigation(
                                    onMoveUp = { if (index == 0) search.requestFocus() else focusChoice(index - 1) },
                                    onMoveDown = { if (index == visible.lastIndex) cancel.requestFocus() else focusChoice(index + 1) }
                                ).dpadFocusOutline(targets.getValue(item))
                                .selectable(item == selected, role = Role.RadioButton, onClick = { onChoose(item) })
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(item == selected, onClick = null, modifier = Modifier.clearAndSetSemantics {})
                            Text(item)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.dpadVerticalFocusNavigation({ focusChoice(visible.lastIndex) || search.requestFocus() }, { true })
                .dpadFocusOutline(cancel, cornerRadius = 24.dp)) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    )
}
