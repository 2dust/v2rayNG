package com.v2ray.ang.ui.tv.logcat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvTopBarSearchField
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberDpadFocusTargets
import com.v2ray.ang.ui.tv.compose.rememberLazyDpadFocus
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.LogcatEntry
import com.v2ray.ang.vm.LogcatViewModel
import kotlinx.coroutines.launch

private enum class LogAction(val icon: Int, val title: Int, val description: Int) {
    Back(R.drawable.ic_tv_arrow_back_24dp, R.string.action_back, R.string.acc_back),
    Update(R.drawable.ic_check_update_24dp, R.string.logcat_update, R.string.acc_refresh),
    Search(R.drawable.ic_search_24dp, R.string.menu_item_search, R.string.acc_search),
    Clear(R.drawable.ic_delete_24dp, R.string.logcat_clear, R.string.acc_clear_log),
    Copy(R.drawable.ic_copy, R.string.logcat_copy, R.string.acc_copy_log),
    Share(R.drawable.ic_share_24dp, R.string.logcat_share, R.string.acc_share_log)
}

@Composable
internal fun TvLogcatScreen(viewModel: LogcatViewModel, onBack: () -> Unit, onShare: () -> Unit) {
    val logs by viewModel.logEntries.collectAsStateWithLifecycle()
    val loading by viewModel.isLoading.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val toolbar = remember { LogAction.entries.associateWith { FocusRequester() } }
    val back = toolbar.getValue(LogAction.Back)
    val searchField = toolbar.getValue(LogAction.Search)
    val clearSearch = remember { FocusRequester() }
    // Log keys include the entire message. Retain them with the log snapshot, never in saved instance state.
    var searching by retain { mutableStateOf(false) }
    var focusedButton by retain { mutableIntStateOf(0) }
    var focusedLog by retain { mutableStateOf<String?>(null) }
    var detail by retain { mutableStateOf<LogcatEntry?>(null) }
    val editor = rememberTvTextFieldState(searchField, restoreEditing = searching)
    val actions = buildMap<LogAction, () -> Unit> {
        put(LogAction.Update, viewModel::loadLogcat)
        if (!searching) put(LogAction.Search) {
            searching = true
            editor.beginEditing()
        }
        put(LogAction.Clear, viewModel::clearLogcat)
        put(LogAction.Copy, viewModel::copyLogcat)
        put(LogAction.Share, onShare)
    }
    val order = buildList {
        add(back)
        if (searching) {
            add(searchField)
            if (query.isNotEmpty()) add(clearSearch)
        }
        actions.keys.mapTo(this, toolbar::getValue)
    }
    val keys = remember(logs) { logs.map { it.key } }
    val targets = rememberDpadFocusTargets(keys, ::FocusRequester)
    val focusRows = remember(keys) { keys.map { listOf(targets.getValue(it)) } }
    val requestRow = rememberLazyDpadFocus(focusRows) { listState.scrollToItem(it) }

    fun onToolbarFocus(target: FocusRequester) {
        focusedLog = null
        focusedButton = order.indexOf(target)
    }

    fun closeSearch() {
        editor.finishEditing()
        back.requestFocus()
        viewModel.filter("")
        searching = false
    }

    fun goToLogs() = targets.values.firstOrNull()?.let(requestRow) ?: false

    BackHandler(enabled = searching, onBack = ::closeSearch)
    val initialRow = remember { focusedLog }
    val initialButton = remember { focusedButton }
    LaunchedEffect(Unit) {
        if (editor.isEditing) return@LaunchedEffect
        val row = targets[initialRow]
        if (row != null && requestRow(row)) return@LaunchedEffect
        requestFocusWhenReady(order.getOrElse(initialButton) { back })
    }

    Scaffold(topBar = {
        Column(Modifier.topBarTraversal()) {
            @Composable
            fun actionButton(action: LogAction, onClick: () -> Unit) {
                val target = toolbar.getValue(action)
                TvIconButton(painterResource(action.icon), stringResource(action.title), onClick,
                    Modifier.onFocusChanged { if (it.isFocused) onToolbarFocus(target) }
                        .dpadTopBarFocusNavigation(target, order, ::goToLogs), target,
                    contentDescription = stringResource(action.description))
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                actionButton(LogAction.Back, if (searching) ::closeSearch else onBack)
                if (searching) {
                    Box(Modifier.weight(1f)) {
                        TvTopBarSearchField(query, viewModel::filter, editor, clearSearch, order, ::goToLogs, ::onToolbarFocus)
                    }
                } else {
                    Text(stringResource(R.string.title_logcat), Modifier.weight(1f).padding(horizontal = 12.dp),
                        style = MaterialTheme.typography.titleLarge)
                }
                actions.forEach { (action, onClick) -> actionButton(action, onClick) }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(innerPadding)
                .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {}),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(logs, key = { _, log -> log.key }) { index, log ->
                fun move(offset: Int) = logs.getOrNull(index + offset)?.let { requestRow(targets.getValue(it.key)) }
                val (tag, content) = remember(log.text) {
                    val header = log.text.substringBefore("):")
                    if (header == log.text) "" to log.text
                    else header.substringBefore('(').trim() to log.text.substringAfter("):").trim()
                }
                Column(Modifier.fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focusedLog = log.key }
                    .dpadVerticalFocusNavigation(onMoveUp = { move(-1) ?: back.requestFocus() }, onMoveDown = { move(1) ?: true })
                    .dpadFocusOutline(targets.getValue(log.key))
                    .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClick = { detail = log }, onLongClick = { Utils.setClipboard(context, log.text) })
                    .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tag.isNotEmpty()) Text(tag, style = MaterialTheme.typography.bodySmall)
                    if (content.isNotEmpty()) Text(content, style = MaterialTheme.typography.bodySmall,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    detail?.let { log ->
        TvLogEntryDialog(log.text, onDismiss = { detail = null })
    }
}

@Composable
private fun TvLogEntryDialog(text: String, onDismiss: () -> Unit) {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    val close = remember { FocusRequester() }
    LaunchedEffect(close) { requestFocusWhenReady(close) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionUp -> -1
                Key.DirectionDown -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) {
                scope.launch { state.scrollBy(state.viewportSize * 0.75f * direction) }
            }
            true
        },
        title = { Text(stringResource(R.string.title_logcat)) },
        text = { Text(text, Modifier.fillMaxWidth().verticalScroll(state), style = MaterialTheme.typography.bodySmall) },
        confirmButton = { TvDialogButton(stringResource(R.string.action_close), onDismiss, focusRequester = close) }
    )
}
