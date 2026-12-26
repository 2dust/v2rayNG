package com.v2ray.ang.ui.tv.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.WebDavConfig
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvActionDialog
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.tvFormImeClearance

internal enum class TvBackupLocation(val title: Int) {
    Local(R.string.backup_location_local), WebDav(R.string.backup_location_webdav)
}

private enum class BackupAction(val title: Int, val icon: Int) {
    Backup(R.string.title_configuration_backup, R.drawable.ic_backup_24dp),
    Share(R.string.title_configuration_share, R.drawable.ic_share_24dp),
    Restore(R.string.title_configuration_restore, R.drawable.ic_restore_24dp),
    Repair(R.string.title_profile_storage_cleanup, R.drawable.ic_delete_24dp),
    WebDav(R.string.title_webdav_config_setting, R.drawable.ic_settings_24dp)
}

@Composable
internal fun TvBackupScreen(
    loading: Boolean, config: WebDavConfig?,
    onBack: () -> Unit, onBackup: (TvBackupLocation) -> Unit, onRestore: (TvBackupLocation) -> Unit,
    onShare: () -> Unit, onRepair: () -> Unit, onSaveWebDav: (WebDavConfig) -> Unit
) {
    val back = remember { FocusRequester() }
    val rows = remember { BackupAction.entries.associateWith { FocusRequester() } }
    var dialog by rememberSaveable { mutableStateOf<BackupAction?>(null) }
    var returnTo by rememberSaveable { mutableStateOf<BackupAction?>(null) }
    var restoring by remember { mutableStateOf(true) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    fun dismiss() { dialog = null }

    fun track(action: BackupAction?) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && dialog == null && !restoring) returnTo = action
    }

    LaunchedEffect(dialog, windowFocused) {
        if (dialog == null && windowFocused) {
            requestFocusWhenReady(rows[returnTo] ?: back)
            restoring = false
        }
    }

    Scaffold(topBar = {
        Column(Modifier.topBarTraversal()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back), onBack,
                    track(null).dpadVerticalFocusNavigation(onMoveUp = { true }, onMoveDown = { rows.values.first().requestFocus() }),
                    back, contentDescription = stringResource(R.string.acc_back))
                Text(stringResource(R.string.title_configuration_backup_restore), Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.titleLarge)
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState())
            .padding(horizontal = 48.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BackupAction.entries.forEachIndexed { index, action ->
                val target = rows.getValue(action)
                val up = BackupAction.entries.getOrNull(index - 1)?.let(rows::getValue) ?: back
                val down = BackupAction.entries.getOrNull(index + 1)?.let(rows::getValue)
                val subtitle = when (action) {
                    BackupAction.Repair -> stringResource(R.string.summary_profile_storage_cleanup)
                    BackupAction.WebDav -> config?.baseUrl
                    else -> null
                }
                Row(track(action).fillMaxWidth()
                    .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {})
                    .dpadVerticalFocusNavigation(onMoveUp = { up.requestFocus() }, onMoveDown = { down?.requestFocus() ?: true })
                    .dpadFocusOutline(target)
                    .dpadClickable {
                        if (!loading) {
                            if (action == BackupAction.Share) onShare() else dialog = action
                        }
                    }.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(action.icon), contentDescription = null)
                    Column {
                        Text(stringResource(action.title), style = MaterialTheme.typography.bodyLarge)
                        if (!subtitle.isNullOrEmpty()) {
                            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    when (val active = dialog) {
        BackupAction.Backup, BackupAction.Restore -> TvActionDialog(
            options = TvBackupLocation.entries, optionText = { stringResource(it.title) },
            onSelected = {
                dismiss()
                if (active == BackupAction.Backup) onBackup(it) else onRestore(it)
            },
            onDismiss = ::dismiss, title = stringResource(active.title)
        )
        BackupAction.Repair -> TvDeleteConfirmDialog(
            message = stringResource(R.string.message_profile_storage_cleanup),
            onConfirm = { dismiss(); onRepair() }, onDismiss = ::dismiss
        )
        BackupAction.WebDav -> TvWebDavDialog(config, onSave = { dismiss(); onSaveWebDav(it) }, onDismiss = ::dismiss)
        else -> Unit
    }
}

private enum class WebDavControl(val title: Int) {
    Url(R.string.title_webdav_url), User(R.string.title_webdav_user),
    Password(R.string.title_webdav_pass), Path(R.string.title_webdav_remote_path),
    Cancel(R.string.action_cancel), Save(R.string.menu_item_save_config)
}

@Composable
private fun TvWebDavDialog(config: WebDavConfig?, onSave: (WebDavConfig) -> Unit, onDismiss: () -> Unit) {
    val initial = config ?: WebDavConfig("")
    val fields = mapOf(
        WebDavControl.Url to rememberTextFieldState(initial.baseUrl),
        WebDavControl.User to rememberTextFieldState(initial.username.orEmpty()),
        WebDavControl.Password to rememberTextFieldState(initial.password.orEmpty()),
        WebDavControl.Path to rememberTextFieldState(initial.remoteBasePath)
    )
    val targets = remember { WebDavControl.entries.associateWith { FocusRequester() } }
    val cancel = targets.getValue(WebDavControl.Cancel)
    val save = targets.getValue(WebDavControl.Save)
    var focused by rememberSaveable { mutableStateOf(WebDavControl.Url) }
    // The dialog can focus its first field before the restoration effect runs.
    val initialFocus = remember { targets.getValue(focused) }
    var overlayPadding by remember { mutableStateOf(0.dp) }

    fun track(control: WebDavControl) = Modifier.onFocusChanged { if (it.isFocused) focused = control }
    @Composable
    fun buttonNavigation(control: WebDavControl) = track(control)
        .dpadOrderedFocusNavigation(targets.getValue(control), listOf(cancel, save))
        .dpadVerticalFocusNavigation(onMoveUp = { targets.getValue(WebDavControl.Path).requestFocus() }, onMoveDown = { true })

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(decorFitsSystemWindows = false),
        modifier = Modifier.imePadding().padding(bottom = overlayPadding),
        title = { Text(stringResource(R.string.title_webdav_config_setting)) },
        text = {
            // The dialog owns the IME insets. Keep the whole scroll viewport above Android TV overlay keyboards.
            val clearance = tvFormImeClearance()
            SideEffect { overlayPadding = clearance }
            val editors = fields.keys.associateWith { rememberTvTextFieldState(targets.getValue(it), restoreEditing = true) }
            LaunchedEffect(Unit) {
                if (editors.none { it.value.isEditing }) requestFocusWhenReady(initialFocus)
            }
            val order = fields.keys.map(targets::getValue)
            Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.keys.forEachIndexed { index, field ->
                    val options = when (field) {
                        WebDavControl.Url -> KeyboardOptions(keyboardType = KeyboardType.Uri)
                        WebDavControl.Password -> KeyboardOptions(keyboardType = KeyboardType.Password)
                        else -> KeyboardOptions.Default
                    }
                    TvFormTextField(stringResource(field.title), fields.getValue(field), editors.getValue(field),
                        modifier = track(field), singleLine = true, keyboardOptions = options,
                        announceValue = field != WebDavControl.Password && field != WebDavControl.Url,
                        passiveModifier = Modifier.dpadLogicalHorizontalNavigation(onMovePrevious = { cancel.requestFocus() }, onMoveNext = {})
                            .dpadVerticalFocusNavigation(
                                onMoveUp = { order.getOrNull(index - 1)?.requestFocus() ?: true },
                                onMoveDown = { (order.getOrNull(index + 1) ?: save).requestFocus() }
                            ))
                }
            }
        },
        dismissButton = {
            TvDialogButton(stringResource(WebDavControl.Cancel.title), onDismiss,
                buttonNavigation(WebDavControl.Cancel), focusRequester = cancel)
        },
        confirmButton = {
            TvDialogButton(stringResource(WebDavControl.Save.title), {
                onSave(initial.copy(
                    baseUrl = fields.getValue(WebDavControl.Url).text.toString().trim(),
                    username = fields.getValue(WebDavControl.User).text.toString().trim().ifEmpty { null },
                    password = fields.getValue(WebDavControl.Password).text.toString(),
                    remoteBasePath = fields.getValue(WebDavControl.Path).text.toString().trim().ifEmpty { AppConfig.WEBDAV_BACKUP_DIR }
                ))
            }, buttonNavigation(WebDavControl.Save), focusRequester = save)
        }
    )
}
