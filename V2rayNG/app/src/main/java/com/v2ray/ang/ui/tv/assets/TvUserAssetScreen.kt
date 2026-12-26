package com.v2ray.ang.ui.tv.assets

import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlCache
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvActionDialog
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberDpadFocusTargets
import com.v2ray.ang.ui.tv.compose.rememberLazyDpadFocus
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.settings.TvSettingsListDialog
import com.v2ray.ang.vm.AssetFileMetadata
import com.v2ray.ang.vm.UserAssetUiState
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date

internal enum class TvAddAssetAction(@StringRes val title: Int) {
    File(R.string.menu_item_add_file), Url(R.string.menu_item_add_url), QRCode(R.string.menu_item_scan_qrcode)
}

private enum class Panel { Add, Source }
private enum class Control { Back, Add, Download, Source, Details, Edit, Delete }
private class AssetTargets {
    val details = FocusRequester()
    val edit = FocusRequester()
    val delete = FocusRequester()
}

private fun AssetUrlCache.canEdit() = assetUrl.locked != true && assetUrl.url != "file"

@Composable
internal fun TvUserAssetScreen(
    uiState: UserAssetUiState,
    source: String,
    busy: Boolean,
    onBack: () -> Unit,
    onSetSource: (String) -> Unit,
    onDownload: () -> Unit,
    onAdd: (TvAddAssetAction) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: suspend (AssetUrlCache) -> Boolean
) {
    val assets = uiState.assets
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val back = remember { FocusRequester() }
    val add = remember { FocusRequester() }
    val download = remember { FocusRequester() }
    val sourceRow = remember { FocusRequester() }
    val toolbar = remember { listOf(back, add, download) }
    val ids = remember(assets) { assets.map { it.guid } }
    val targets = rememberDpadFocusTargets(ids, ::AssetTargets)
    val orders = remember(assets, targets) {
        assets.map { asset ->
            val target = targets.getValue(asset.guid)
            listOfNotNull(target.details, target.edit.takeIf { asset.canEdit() }, target.delete)
        }
    }
    val requestRow = rememberLazyDpadFocus(listOf(listOf(sourceRow)) + orders) { list.scrollToItem(it) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastControl by rememberSaveable { mutableStateOf(Control.Back) }
    var lastAsset by rememberSaveable { mutableStateOf<String?>(null) }
    var restoring by remember { mutableStateOf(true) }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused

    fun rowTarget(asset: AssetUrlCache, control: Control): FocusRequester {
        val target = targets.getValue(asset.guid)
        return when (control) {
            Control.Edit -> if (asset.canEdit()) target.edit else target.delete
            Control.Delete -> target.delete
            else -> target.details
        }
    }

    fun track(control: Control, assetId: String? = null) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && !restoring && panel == null && deleteId == null) {
            lastControl = control
            lastAsset = assetId
        }
    }

    LaunchedEffect(assets, windowFocused, panel, deleteId, returnTo) {
        if (!windowFocused || panel != null || deleteId != null) return@LaunchedEffect
        val lastRow = assets.firstOrNull { it.guid == lastAsset }
        val target = returnTo ?: if (restoring) {
            if (lastAsset != null && assets.isEmpty()) return@LaunchedEffect
            when (lastControl) {
                Control.Back -> back
                Control.Add -> add
                Control.Download -> download
                Control.Source -> sourceRow
                else -> lastRow?.let { rowTarget(it, lastControl) } ?: sourceRow
            }
        } else if (lastAsset != null && lastRow == null) {
            // Deleting a source in its editor removes the focused row on return.
            sourceRow
        } else return@LaunchedEffect
        restoring = false
        if (target in toolbar) requestFocusWhenReady(target) else if (!requestRow(target)) requestRow(sourceRow)
        returnTo = null
    }

    @Composable
    fun toolbarTarget(control: Control, target: FocusRequester) =
        track(control).dpadTopBarFocusNavigation(target, toolbar) { requestRow(sourceRow) }

    Scaffold(topBar = {
        Column(Modifier.topBarTraversal()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TvIconButton(painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back), onBack,
                    toolbarTarget(Control.Back, back), back, contentDescription = stringResource(R.string.acc_back))
                Text(stringResource(R.string.title_user_asset_setting), Modifier.weight(1f).padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TvIconButton(painterResource(R.drawable.ic_add_24dp), stringResource(R.string.menu_item_add_asset),
                    { panel = Panel.Add }, toolbarTarget(Control.Add, add), add, contentDescription = stringResource(R.string.acc_add_asset))
                TvIconButton(painterResource(R.drawable.ic_cloud_download_24dp), stringResource(R.string.menu_item_download_file),
                    { if (!busy) onDownload() }, toolbarTarget(Control.Download, download), download,
                    contentDescription = stringResource(R.string.acc_download_file))
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { innerPadding ->
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp)) {
            item(key = "geo_source") {
                Column(
                    track(Control.Source).fillMaxWidth()
                        .dpadOrderedFocusNavigation(sourceRow, listOf(sourceRow), onBeforeFirst = { back.requestFocus() })
                        .dpadVerticalFocusNavigation(onMoveUp = { back.requestFocus() },
                            onMoveDown = { orders.firstOrNull()?.first()?.let(requestRow) ?: true })
                        .dpadFocusOutline(sourceRow)
                        .dpadClickable { panel = Panel.Source }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(stringResource(R.string.asset_geo_files_sources), style = MaterialTheme.typography.bodyLarge)
                    Text(source, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
            itemsIndexed(assets, key = { _, asset -> asset.guid }) { index, asset ->
                @Composable
                fun navigation(control: Control): Modifier {
                    val current = rowTarget(asset, control)
                    return track(control, asset.guid)
                        .dpadOrderedFocusNavigation(current, orders[index],
                            onBeforeFirst = if (control == Control.Details) ({ back.requestFocus() }) else null,
                            requestFocus = requestRow)
                        .dpadVerticalFocusNavigation(
                            onMoveUp = { requestRow(assets.getOrNull(index - 1)?.let { rowTarget(it, control) } ?: sourceRow) },
                            onMoveDown = { assets.getOrNull(index + 1)?.let { requestRow(rowTarget(it, control)) } ?: true }
                        )
                }

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AssetDetails(asset, uiState.fileMetadata[asset.guid], uiState.downloadingItem == asset.assetUrl.remarks,
                        navigation(Control.Details).weight(1f).dpadFocusOutline(rowTarget(asset, Control.Details)).focusable())
                    if (asset.canEdit()) {
                        TvIconButton(painterResource(R.drawable.ic_edit_24dp), stringResource(R.string.action_edit),
                            { onEdit(asset.guid) }, navigation(Control.Edit), rowTarget(asset, Control.Edit),
                            contentDescription = stringResource(R.string.acc_edit))
                    }
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                        { if (!busy) deleteId = asset.guid }, navigation(Control.Delete), rowTarget(asset, Control.Delete),
                        contentDescription = stringResource(R.string.acc_delete))
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
        }
    }

    when (panel) {
        Panel.Add -> TvActionDialog(TvAddAssetAction.entries, { stringResource(it.title) }, onSelected = {
            panel = null
            returnTo = add
            onAdd(it)
        }, onDismiss = { panel = null; returnTo = add })
        Panel.Source -> TvSettingsListDialog(
            title = stringResource(R.string.asset_geo_files_sources),
            options = AppConfig.GEO_FILES_SOURCES.map { it to it },
            selectedValue = source,
            onSelected = {
                panel = null
                returnTo = sourceRow
                if (it != source) onSetSource(it)
            },
            onDismiss = { panel = null; returnTo = sourceRow }
        )
        null -> Unit
    }

    assets.firstOrNull { it.guid == deleteId }?.let { asset ->
        TvDeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_asset_file),
            itemName = asset.assetUrl.remarks,
            onDismiss = { deleteId = null; returnTo = rowTarget(asset, Control.Delete) },
            onConfirm = {
                val index = assets.indexOf(asset)
                val neighbor = assets.getOrNull(index + 1) ?: assets.getOrNull(index - 1)
                deleteId = null
                lastAsset = null // The explicit deletion below already picks a return target.
                scope.launch {
                    returnTo = if (onDelete(asset)) neighbor?.let { rowTarget(it, Control.Delete) } ?: sourceRow
                    else rowTarget(asset, Control.Delete)
                }
            }
        )
    }
}

@Composable
private fun AssetDetails(asset: AssetUrlCache, metadata: AssetFileMetadata?, downloading: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val description = if (metadata == null) stringResource(R.string.msg_file_not_found) else remember(context, locale, metadata) {
        val size = Formatter.formatFileSize(context, metadata.length)
        val skeleton = if (DateFormat.is24HourFormat(context)) "yMMMdHm" else "yMMMdhm"
        val date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(Date(metadata.lastModified))
        "$size  •  $date"
    }
    Column(modifier.semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(asset.assetUrl.remarks, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (downloading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}
