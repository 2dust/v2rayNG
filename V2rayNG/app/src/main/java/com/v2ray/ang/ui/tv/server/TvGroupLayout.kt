package com.v2ray.ang.ui.tv.server

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvSearchableOptionsDialog
import com.v2ray.ang.ui.tv.compose.TvTextFieldState
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.recordTvEditorState
import com.v2ray.ang.ui.tv.compose.rememberDpadFocusTargets
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.tvFormImeClearance
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val FILTER = "filter"
internal const val REMARKS = "remarks"
private const val BACK = "back"
private const val SAVE = "save"
private const val DELETE = "delete"

internal class GroupFocus(
    private val targets: Map<String, FocusRequester>,
    private val order: List<String>,
    val editors: Map<String, TvTextFieldState>,
    private val onFocus: (String) -> Unit,
    val dialog: String?,
    val open: (String) -> Unit,
    val restoreFocus: (String) -> Unit
) {
    operator fun get(id: String) = targets.getValue(id)

    fun track(id: String) = Modifier.onFocusChanged { if (it.isFocused) onFocus(id) }

    fun row(id: String, action: String? = null) = track(id).then(navigation(id, action))

    fun navigation(id: String, action: String? = null): Modifier {
        val index = order.indexOf(id)
        return Modifier.focusProperties {
            start = get(BACK)
            end = action?.let { get(it) } ?: FocusRequester.Cancel
            up = order.getOrNull(index - 1)?.let { get(it) } ?: get(BACK)
            down = order.getOrNull(index + 1)?.let { get(it) } ?: FocusRequester.Cancel
        }
    }
}

@Composable
internal fun TvGroupLayout(
    profile: ProfileItem, rows: List<String>, actions: List<String>, busy: Boolean, onBack: () -> Unit,
    onSave: (String) -> Unit, onDelete: (() -> Unit)?, remarks: TextFieldState = rememberTextFieldState(profile.remarks),
    content: @Composable (GroupFocus) -> Unit
) {
    var invalid by rememberSaveable(remarks.text.toString()) { mutableStateOf(false) }
    val toolbar = if (onDelete != null) listOf(BACK, SAVE, DELETE) else listOf(BACK, SAVE)
    val order = listOf(REMARKS) + rows
    val targets = rememberDpadFocusTargets(toolbar + order + actions) { FocusRequester() }
    val back = targets.getValue(BACK)
    val editors = listOfNotNull(REMARKS, FILTER.takeIf { it in rows }).associateWith { id ->
        key(id) { rememberTvTextFieldState(targets.getValue(id), restoreEditing = true) }
    }
    val saved = rememberSaveable { mutableStateOf(BACK) }
    var focused by remember { mutableStateOf(saved.value) }
    var restore by remember { mutableStateOf<String?>(saved.value) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    recordTvEditorState(focused, saved, enabled = windowFocused && restore == null && dialog == null)
    val focus = GroupFocus(targets, order, editors,
        onFocus = { if (windowFocused && dialog == null) focused = it },
        dialog = dialog, open = { dialog = it }, restoreFocus = { restore = it; dialog = null })

    LaunchedEffect(windowFocused, dialog, restore) {
        val id = restore ?: return@LaunchedEffect
        if (!windowFocused || dialog != null) return@LaunchedEffect
        if (editors.values.none { it.isEditing }) requestFocusWhenReady(targets[id] ?: back)
        restore = null
    }
    BackHandler(enabled = busy) {}

    // Disabling the focused Save button would move focus to Back on a failed save.
    fun save() {
        if (busy) return
        val name = remarks.text.toString().trim()
        invalid = name.isEmpty()
        if (invalid) restore = REMARKS else onSave(name)
    }

    val barOrder = toolbar.map { focus[it] }
    @Composable
    fun bar(id: String) = focus.track(id).dpadTopBarFocusNavigation(focus[id], barOrder) {
        focus[REMARKS].requestFocus()
    }

    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    { if (!busy) onBack() }, bar(BACK), back, contentDescription = stringResource(R.string.acc_back))
                Text(profile.configType.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvIconButton(painterResource(R.drawable.ic_fab_check), stringResource(R.string.menu_item_save_config),
                    ::save, bar(SAVE), focus[SAVE], contentDescription = stringResource(R.string.acc_save))
                if (onDelete != null) {
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                        { dialog = DELETE }, bar(DELETE), focus[DELETE], enabled = !busy, contentDescription = stringResource(R.string.acc_delete))
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .padding(bottom = tvFormImeClearance()).verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvFormTextField(stringResource(R.string.server_lab_remarks), remarks, editors.getValue(REMARKS), focus.track(REMARKS),
                focus.navigation(REMARKS), enabled = !busy, singleLine = true, isError = invalid)
            content(focus)
        }
    }

    if (dialog == DELETE && onDelete != null) {
        val message = if (profile.configType == EConfigType.POLICYGROUP) R.string.confirm_delete_policy_group else R.string.confirm_delete_profile
        TvDeleteConfirmDialog(stringResource(message), onConfirm = { dialog = null; onDelete() },
            onDismiss = { focus.restoreFocus(DELETE) }, itemName = profile.remarks)
    }
}

@Composable
internal fun TvGroupPicker(
    title: String, selected: String, load: () -> List<String>, onChoose: (String) -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val choices by produceState<List<String>?>(null) {
        try {
            value = withContext(Dispatchers.IO) { load() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to load group members", e)
            context.toastError(R.string.toast_failure)
            onDismiss()
        }
    }
    val options = choices
    if (options == null) {
        Dialog(onDismissRequest = onDismiss) { LinearProgressIndicator() }
    } else {
        // Keep an unavailable name in the draft, but never offer it as a replacement.
        TvSearchableOptionsDialog(title, options, selected.takeIf { it in options }.orEmpty(), onChoose, onDismiss)
    }
}
