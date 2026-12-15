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
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.recordTvEditorState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.tvFormImeClearance
import kotlinx.coroutines.launch

@Composable
internal fun TvOutboundEditor(
    initial: ProfileItem, canDelete: Boolean, busy: Boolean, onBack: () -> Unit,
    onSave: (ProfileItem) -> Int?, onDelete: () -> Unit, onFetchFingerprint: suspend (ProfileItem) -> String?
) {
    val draft = rememberSaveable(saver = TvOutboundDraft.Saver) { TvOutboundDraft(initial) }
    val savedFocus = rememberSaveable { mutableStateOf(R.string.action_back) }
    val dialog = rememberSaveable { mutableStateOf<Int?>(null) }
    val fields = remember { TvOutboundFields(savedFocus.value, dialog.value) }
    var fetching by remember { mutableStateOf(false) }
    val back = fields.target(R.string.action_back)
    val save = fields.target(R.string.menu_item_save_config)
    val delete = fields.target(R.string.action_delete)
    val toolbar = if (canDelete) listOf(back, save, delete) else listOf(back, save)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    recordTvEditorState(fields.focused, savedFocus, windowFocused && fields.dialog == null && fields.restore == null)
    recordTvEditorState(fields.dialog, dialog)

    LaunchedEffect(windowFocused, fields.dialog, fields.restore) {
        val label = fields.restore ?: return@LaunchedEffect
        if (!windowFocused || fields.dialog != null) return@LaunchedEffect
        if (!fields.isEditing) requestFocusWhenReady(fields.target(label), back)
        fields.restore = null
    }

    fun saveDraft() {
        val error = onSave(draft.toProfileItem(initial))
        fields.invalid = error
        if (error != null) fields.restore = error
    }

    @Composable
    fun bar(label: Int) = fields.track(label).dpadTopBarFocusNavigation(fields.target(label), toolbar) {
        fields.target(R.string.server_lab_remarks).requestFocus()
    }

    BackHandler(enabled = busy) {}
    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    onBack, bar(R.string.action_back), back, enabled = !busy, contentDescription = stringResource(R.string.acc_back))
                Text(initial.configType.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvIconButton(painterResource(R.drawable.ic_fab_check), stringResource(R.string.menu_item_save_config),
                    ::saveDraft, bar(R.string.menu_item_save_config), save, enabled = !busy, contentDescription = stringResource(R.string.acc_save))
                if (canDelete) {
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                        { fields.dialog = R.string.action_delete }, bar(R.string.action_delete), delete,
                        enabled = !busy, contentDescription = stringResource(R.string.acc_delete))
                }
            }
            if (busy || fetching) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { padding ->
        val scope = rememberCoroutineScope()
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().padding(bottom = tvFormImeClearance())
                .verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            fields.ProtocolFields(draft) {
                if (!fetching) scope.launch {
                    fetching = true
                    try {
                        onFetchFingerprint(draft.toProfileItem(initial))?.let { draft.pinnedCA256.setTextAndPlaceCursorAtEnd(it) }
                    } finally {
                        fetching = false
                    }
                }
            }
        }
    }
    if (fields.dialog == R.string.action_delete) {
        fun close() { fields.dialog = null; fields.restore = R.string.action_delete }
        TvDeleteConfirmDialog(
            stringResource(R.string.confirm_delete_profile), itemName = initial.remarks,
            onConfirm = { close(); onDelete() }, onDismiss = ::close
        )
    }
}
