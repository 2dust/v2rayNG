package com.v2ray.ang.ui.tv.assets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvFormInput
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.recordTvEditorState
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.settings.tvSettingsImeClearance

private enum class SourceControl { Back, Save, Delete, Remarks, Url }

@Composable
internal fun TvUserAssetUrlScreen(
    source: AssetUrlItem, existing: Boolean,
    onBack: () -> Unit, onSave: (String, String) -> Unit, onDelete: () -> Unit
) {
    val targets = remember { SourceControl.entries.associateWith { FocusRequester() } }
    val back = targets.getValue(SourceControl.Back)
    val remarksTarget = targets.getValue(SourceControl.Remarks)
    val urlTarget = targets.getValue(SourceControl.Url)
    val toolbar = if (existing) listOf(back, targets.getValue(SourceControl.Save), targets.getValue(SourceControl.Delete))
        else listOf(back, targets.getValue(SourceControl.Save))
    val remarksEditor = rememberTvTextFieldState(remarksTarget, restoreEditing = true)
    val urlEditor = rememberTvTextFieldState(urlTarget, restoreEditing = true)
    val remarks = rememberTextFieldState(source.remarks)
    val url = rememberTextFieldState(source.url)
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val savedFocus = rememberSaveable { mutableStateOf(SourceControl.Back) }
    var focused by remember { mutableStateOf(savedFocus.value) }
    var restore by remember { mutableStateOf<SourceControl?>(savedFocus.value) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    recordTvEditorState(focused, savedFocus, enabled = windowFocused && !confirmDelete && restore == null)

    fun track(control: SourceControl) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && !confirmDelete) focused = control
    }

    LaunchedEffect(windowFocused, confirmDelete, restore) {
        val control = restore ?: return@LaunchedEffect
        if (!windowFocused || confirmDelete) return@LaunchedEffect
        if (!remarksEditor.isEditing && !urlEditor.isEditing) requestFocusWhenReady(targets.getValue(control), back)
        restore = null
    }

    fun save() {
        showErrors = true
        when {
            remarks.text.isBlank() -> restore = SourceControl.Remarks
            url.text.isBlank() -> restore = SourceControl.Url
            else -> onSave(remarks.text.toString(), url.text.toString())
        }
    }

    @Composable
    fun bar(control: SourceControl) = track(control).dpadTopBarFocusNavigation(targets.getValue(control), toolbar) {
        remarksTarget.requestFocus()
    }

    Scaffold(topBar = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back), onBack,
                bar(SourceControl.Back), back, contentDescription = stringResource(R.string.acc_back))
            Text(stringResource(R.string.title_user_asset_add_url), Modifier.weight(1f).padding(horizontal = 12.dp),
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TvIconButton(painterResource(R.drawable.ic_fab_check), stringResource(R.string.routing_settings_save), ::save,
                bar(SourceControl.Save), targets.getValue(SourceControl.Save), contentDescription = stringResource(R.string.acc_save))
            if (existing) {
                TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                    { confirmDelete = true }, bar(SourceControl.Delete), targets.getValue(SourceControl.Delete),
                    contentDescription = stringResource(R.string.acc_delete))
            }
        }
    }) { innerPadding ->
        @Composable
        fun navigation(target: FocusRequester, previous: FocusRequester, next: FocusRequester?) =
            Modifier.dpadOrderedFocusNavigation(target, listOf(target), onBeforeFirst = { back.requestFocus() })
                .dpadVerticalFocusNavigation(onMoveUp = { previous.requestFocus() }, onMoveDown = { next?.requestFocus() ?: true })

        val overlayPadding = tvSettingsImeClearance(
            remarksEditor.imeWasVisible || urlEditor.imeWasVisible, WindowInsets.ime.getBottom(LocalDensity.current)
        )
        val invalid = stringResource(R.string.acc_invalid_field_value)
        Column(
            Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 48.dp, vertical = 8.dp).padding(bottom = overlayPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TvFormInput(stringResource(R.string.sub_setting_remarks), remarks, remarksEditor, track(SourceControl.Remarks),
                navigation(remarksTarget, back, urlTarget), singleLine = true, isError = showErrors && remarks.text.isBlank(),
                errorDescription = invalid)
            TvFormInput(stringResource(R.string.title_url), url, urlEditor, track(SourceControl.Url),
                navigation(urlTarget, remarksTarget, null), singleLine = true, isError = showErrors && url.text.isBlank(),
                announceValue = false, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), errorDescription = invalid)
        }
    }

    if (confirmDelete) {
        TvDeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_asset_source),
            itemName = source.remarks,
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false; restore = SourceControl.Delete }
        )
    }
}
