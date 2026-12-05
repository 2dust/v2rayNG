package com.v2ray.ang.ui.mobile

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.CollapsiblePreferenceGroupHeader
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar

internal enum class BulkEntryMode(val separator: String, val label: Int) {
    Lines("\n", R.string.routing_one_per_line),
    Commas(",", R.string.routing_comma_separated);

    companion object {
        val default = Lines
    }

    fun parse(text: String): List<String> {
        val entries = if (this == Lines) text.lines() else text.split(',')
        return entries.map(String::trim).filter(String::isNotEmpty)
    }
}

// A picker result edits the dialog draft. Only confirmation may change the rule.
internal data class PackagePickerDraft(val text: String) {
    companion object {
        fun fromSelection(packages: List<String>) = PackagePickerDraft(packages.joinToString(", "))
    }

    fun finish(existing: List<String>, confirmed: Boolean): List<String> {
        if (!confirmed) return existing
        val seen = existing.toMutableSet()
        return existing + BulkEntryMode.Commas.parse(text).filter(seen::add)
    }
}

/** Keep original indices so a filtered row edits only the selected occurrence. */
@Composable
internal fun RoutingValueEditor(
    label: String,
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    entryHint: String? = null,
    pickPackages: Boolean = false
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    CollapsiblePreferenceGroupHeader(
        title = "$label (${values.size})",
        expanded = expanded,
        onExpandedChange = { expanded = it }
    )
    if (!expanded) return

    var query by rememberSaveable(label) { mutableStateOf("") }
    var showTextEditor by rememberSaveable(label) { mutableStateOf(false) }
    var editIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    val visibleIndices = remember(values, query) {
        values.indices.filter { values[it].contains(query.trim(), ignoreCase = true) }
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text(stringResource(R.string.menu_item_search)) },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { editIndex = values.size }) {
                Icon(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.routing_add_entry))
            }
        }
        if (query.isNotBlank() && visibleIndices.isEmpty()) {
            Text(stringResource(R.string.routing_no_matches), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { showTextEditor = true }) {
            Text(stringResource(R.string.routing_bulk_edit))
        }
        val listState = rememberLazyListState()
        val maxHeight = (LocalWindowInfo.current.containerDpSize.height * 0.55f).coerceAtMost(480.dp)
        // At either edge, keep the rest of this drag or fling inside the scrollable list.
        val scrollBoundary = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                    Offset(0f, available.y)

                override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                    Velocity(0f, available.y)
            }
        }
        val overflows = listState.canScrollForward || listState.canScrollBackward
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .then(if (overflows) Modifier.nestedScroll(scrollBoundary) else Modifier)
                .verticalScrollbar(listState, alwaysVisible = true)
        ) {
            items(visibleIndices, key = { it }) { index ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { editIndex = index },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = values[index],
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = {
                        onValuesChange(values.toMutableList().apply { removeAt(index) })
                    }) {
                        Icon(painterResource(R.drawable.ic_delete_24dp),
                            stringResource(R.string.routing_delete_entry, values[index]))
                    }
                }
            }
        }
    }

    val index = editIndex
    if (showTextEditor || index != null) {
        var mode by rememberSaveable { mutableStateOf(BulkEntryMode.default) }
        val original = remember(values, index, mode) {
            if (index == null) values.joinToString(mode.separator)
            else values.getOrNull(index).orEmpty()
        }
        var draft by rememberSaveable { mutableStateOf(original) }
        val addingPackages = pickPackages && index == values.size
        fun close(confirmPackages: Boolean = false) {
            if (addingPackages) {
                val result = PackagePickerDraft(draft).finish(values, confirmed = confirmPackages)
                if (result != values) {
                    onValuesChange(result)
                    query = ""
                }
            }
            editIndex = null
            showTextEditor = false
        }
        val title = when (index) {
            null -> R.string.routing_bulk_edit
            values.size -> R.string.routing_add_entry
            else -> R.string.action_edit
        }
        AlertDialog(
            onDismissRequest = { close() },
            title = { Text(stringResource(title)) },
            text = {
                Column {
                    if (index == null) {
                        Column(Modifier.selectableGroup()) {
                            BulkEntryMode.entries.forEach { option ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().selectable(
                                        selected = mode == option,
                                        role = Role.RadioButton,
                                        onClick = {
                                            // Reformat pristine values, but keep pasted or typed text for reinterpretation.
                                            if (draft == original) draft = values.joinToString(option.separator)
                                            mode = option
                                        }
                                    ).heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = mode == option, onClick = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(option.label))
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(label) },
                        placeholder = entryHint?.let { { Text(it) } },
                        minLines = if (index == null) 3 else 1,
                        maxLines = 8
                    )
                    if (addingPackages) {
                        val context = LocalContext.current
                        val pickerTitle = stringResource(R.string.routing_settings_process_select)
                        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                            if (result.resultCode == Activity.RESULT_OK) {
                                draft = PackagePickerDraft.fromSelection(AppPickerActivity.getSelectedPackages(result.data)).text
                            }
                        }
                        TextButton(onClick = {
                            launcher.launch(AppPickerActivity.createIntent(context, BulkEntryMode.Commas.parse(draft), pickerTitle))
                        }) {
                            Icon(painterResource(R.drawable.ic_per_apps_24dp), contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(pickerTitle)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = index == null || draft.isNotBlank(), onClick = {
                    if (!addingPackages && draft != original) {
                        if (index == null) {
                            onValuesChange(mode.parse(draft))
                        } else {
                            val updated = values.toMutableList()
                            if (index == updated.size) updated.add(draft.trim()) else updated[index] = draft.trim()
                            onValuesChange(updated)
                            query = ""
                        }
                    }
                    close(confirmPackages = true)
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { close() }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}
