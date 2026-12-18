package com.v2ray.ang.ui.tv.subscription

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.ui.tv.compose.DpadReorderItem
import com.v2ray.ang.ui.tv.compose.TvActionDialog
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvQRCodeDialog
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.focusAfterRemoval
import com.v2ray.ang.ui.tv.compose.keepDpadReorderItemVisible
import com.v2ray.ang.ui.tv.compose.rememberDpadFocusTargets
import com.v2ray.ang.ui.tv.compose.rememberLazyDpadFocus
import com.v2ray.ang.ui.tv.compose.rememberSyncedDpadReorderState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.ui.tv.compose.verticalDpadReorderTarget
import com.v2ray.ang.vm.SubscriptionsViewModel
import kotlinx.coroutines.launch

internal enum class SubscriptionControl { Back, Add, Update, UpdateMore, Group, Refresh, Share, Edit, Delete, Enable }

private val toolbarControls = listOf(SubscriptionControl.Back, SubscriptionControl.Add, SubscriptionControl.Update, SubscriptionControl.UpdateMore)
private val linkedControls = listOf(SubscriptionControl.Group, SubscriptionControl.Refresh, SubscriptionControl.Share,
    SubscriptionControl.Edit, SubscriptionControl.Delete, SubscriptionControl.Enable)
private val localControls = linkedControls - setOf(SubscriptionControl.Refresh, SubscriptionControl.Share, SubscriptionControl.Enable)

/** Sharing needs Optional URL; updating needs only something to update from. */
internal fun SubscriptionItem.rowControls(): List<SubscriptionControl> = when {
    url.isNotBlank() -> linkedControls
    hasUpdateSource() -> linkedControls - SubscriptionControl.Share
    else -> localControls
}

private enum class SubscriptionShare(@StringRes val label: Int) {
    QRCode(R.string.share_subscription_qrcode), Clipboard(R.string.share_subscription_clipboard)
}

@Composable
internal fun TvSubscriptionList(
    subscriptions: SubscriptionsViewModel, ready: Boolean, updating: Boolean,
    onBack: () -> Unit, onOpenEditor: (String?) -> Unit, onUpdate: (String?) -> Unit,
    getUpdatableSubscriptions: () -> List<SubscriptionCache>, onSetUpdateOption: (String, Boolean) -> Unit,
    onUpdateMore: (List<String>) -> Unit
) {
    val groups by subscriptions.subsFlow.collectAsStateWithLifecycle()
    val bitmap by subscriptions.qrCode.collectAsStateWithLifecycle()
    val ids = remember(groups) { groups.map { it.guid } }
    val toolbar = remember { toolbarControls.associateWith { FocusRequester() } }
    val back = toolbar.getValue(SubscriptionControl.Back)
    val targets = rememberDpadFocusTargets(ids) { linkedControls.associateWith { FocusRequester() } }
    val rowTargets = remember(groups, targets) {
        groups.associate { (id, group) ->
            id to group.rowControls().associateWith(targets.getValue(id)::getValue)
        }
    }
    val list = rememberLazyListState()
    val focusRows = remember(ids, rowTargets) { ids.map { rowTargets.getValue(it).values.toList() } }
    val requestRow = rememberLazyDpadFocus(focusRows) { list.scrollToItem(it) }
    fun targetFor(id: String?, control: SubscriptionControl) = rowTargets[id]?.let {
        it[control] ?: it[SubscriptionControl.Edit]
    }
    val reorder = rememberSyncedDpadReorderState(ids) { key, index ->
        list.keepDpadReorderItemVisible(key, index)
        rowTargets[key]?.get(SubscriptionControl.Group)?.requestFocus()
    }

    var focusedControl by rememberSaveable { mutableStateOf(SubscriptionControl.Back) }
    var focusedId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorNeighbor by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable { mutableStateOf<SubscriptionControl?>(null) }
    var restoreOnReturn by remember { mutableStateOf(true) }
    var removing by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current
    val scope = rememberCoroutineScope()
    fun track(control: SubscriptionControl, id: String? = null) = Modifier.onFocusChanged {
        if (it.isFocused && windowFocused && !restoreOnReturn) {
            focusedControl = control
            focusedId = id
        }
    }

    fun rememberOrigin(control: SubscriptionControl, id: String? = null) {
        focusedControl = control
        focusedId = id
        restoreOnReturn = true
    }
    fun openDialog(control: SubscriptionControl, id: String? = null) {
        rememberOrigin(control, id)
        dialog = control
    }
    fun edit(control: SubscriptionControl, id: String? = null) {
        editorNeighbor = id?.let { focusAfterRemoval(ids, it) }
        rememberOrigin(control, id)
        onOpenEditor(id)
    }

    LaunchedEffect(ready, windowFocused, dialog, bitmap, removing) {
        if (!restoreOnReturn || !ready || !windowFocused || dialog != null || bitmap != null || removing) return@LaunchedEffect
        inputMode.requestInputMode(InputMode.Keyboard)
        val target = targetFor(focusedId, focusedControl) ?: targetFor(editorNeighbor, SubscriptionControl.Group)
        if (target == null || !requestRow(target)) requestFocusWhenReady(toolbar[focusedControl] ?: back)
        editorNeighbor = null
        restoreOnReturn = false
    }

    @Composable
    fun topAction(control: SubscriptionControl, icon: Int, label: Int, description: Int, onClick: () -> Unit) {
        val target = toolbar.getValue(control)
        TvIconButton(painterResource(icon), stringResource(label), onClick,
            track(control).dpadTopBarFocusNavigation(target, toolbar.values.toList()) {
                targetFor(ids.firstOrNull(), SubscriptionControl.Group)?.let(requestRow) ?: true
            }, target, contentDescription = stringResource(description))
    }

    Scaffold(topBar = {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                topAction(SubscriptionControl.Back, R.drawable.ic_tv_arrow_back_24dp, R.string.action_back, R.string.acc_back, onBack)
                Text(stringResource(R.string.title_sub_setting), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                topAction(SubscriptionControl.Add, R.drawable.ic_add_24dp, R.string.action_add_subscription, R.string.acc_add_subscription) {
                    edit(SubscriptionControl.Add)
                }
                topAction(SubscriptionControl.Update, R.drawable.ic_cloud_download_24dp, R.string.action_update_subscriptions,
                    R.string.acc_update_subscriptions) { if (ready && !updating) onUpdate(null) }
                topAction(SubscriptionControl.UpdateMore, R.drawable.ic_settings_24dp, R.string.title_sub_update_more,
                    R.string.title_sub_update_more) { if (ready && !updating) openDialog(SubscriptionControl.UpdateMore) }
            }
            if (!ready || updating) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { padding ->
        LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).padding(horizontal = 48.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ready && groups.isEmpty()) {
                item { Text(stringResource(R.string.title_update_subscription_no_subscription), Modifier.padding(16.dp)) }
            }
            itemsIndexed(groups, key = { _, group -> group.guid }) { index, (id, group) ->
                val handles = rowTargets.getValue(id)
                val navigation: @Composable (SubscriptionControl) -> Modifier = { control ->
                    val target = handles.getValue(control)
                    track(control, id).focusRequester(target)
                        .dpadOrderedFocusNavigation(target, handles.values.toList(), onBeforeFirst = { back.requestFocus() })
                        .dpadVerticalFocusNavigation({ targetFor(ids.getOrNull(index - 1), control)?.let(requestRow) ?: back.requestFocus() },
                            { targetFor(ids.getOrNull(index + 1), control)?.let(requestRow) ?: true })
                }
                val movement = DpadReorderItem(reorder, id, index, groups.size, ::verticalDpadReorderTarget) { _, to ->
                    ids.getOrNull(to)?.let { subscriptions.moveById(id, it) }
                }
                Column(Modifier.zIndex(if (reorder.isMoving(id)) 1f else 0f)) {
                    TvSubscriptionRow(group, handles.keys, navigation, movement, { edit(it, id) },
                        onRefresh = { if (ready && !updating) onUpdate(id) },
                        onShare = { openDialog(SubscriptionControl.Share, id) },
                        onDelete = { openDialog(SubscriptionControl.Delete, id) },
                        onEnable = { subscriptions.setEnabled(id, it) })
                    HorizontalDivider(Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    val dismiss = { dialog = null }
    val selected = groups.find { it.guid == focusedId }
    if (ready) {
        when (dialog) {
            SubscriptionControl.UpdateMore -> {
                TvSubscriptionUpdateDialog(getUpdatableSubscriptions, onSetUpdateOption,
                    onConfirm = { ids -> dismiss(); onUpdateMore(ids) }, onDismiss = dismiss)
            }
            SubscriptionControl.Share -> if (selected != null && selected.subscription.url.isNotBlank()) {
                TvActionDialog(SubscriptionShare.entries, { stringResource(it.label) }, onSelected = { action ->
                    dismiss()
                    when (action) {
                        SubscriptionShare.QRCode -> subscriptions.shareQRCode(selected.subscription.url)
                        SubscriptionShare.Clipboard -> subscriptions.shareClipboard(selected.subscription.url)
                    }
                }, onDismiss = dismiss)
            } else LaunchedEffect(Unit) { dismiss() }
            SubscriptionControl.Delete -> if (selected != null) {
                TvDeleteConfirmDialog(stringResource(R.string.confirm_delete_subscription_group), itemName = selected.subscription.remarks,
                    onDismiss = dismiss, onConfirm = {
                        val next = focusAfterRemoval(ids, selected.guid)
                        removing = true
                        dismiss()
                        scope.launch {
                            subscriptions.removeInBackground(selected.guid).join()
                            if (subscriptions.subsFlow.value.none { it.guid == selected.guid }) {
                                rememberOrigin(if (next == null) SubscriptionControl.Add else SubscriptionControl.Group, next)
                            }
                            removing = false
                        }
                    })
            } else LaunchedEffect(Unit) { dismiss() }
            else -> Unit
        }
    }
    bitmap?.let { TvQRCodeDialog(it, subscriptions::dismissQRCode) }
}
