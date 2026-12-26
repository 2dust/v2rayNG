package com.v2ray.ang.ui.tv.apppicker

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadPopupHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady

internal enum class PickerControl {
    Back, Search, Input, Clear, More;

    companion object {
        fun visible(searchOpen: Boolean, hasQuery: Boolean): List<PickerControl> = when {
            !searchOpen -> listOf(Back, Search, More)
            hasQuery -> listOf(Back, Input, Clear, More)
            else -> listOf(Back, Input, More)
        }
    }
}

internal class TvAppMenuAction(@StringRes val label: Int, val run: () -> Unit)

internal class TvAppSelectionHeader(
    val controls: List<FocusRequester>,
    val content: @Composable (back: FocusRequester, up: FocusRequester, moveToApps: () -> Boolean, onFocused: (FocusRequester) -> Unit) -> Unit
) {
    val entry get() = controls.first()
}

@Composable
internal fun TvAppSelectionScreen(
    title: String,
    apps: List<AppInfo>,
    loading: Boolean,
    selection: Set<String>,
    onBack: () -> Unit,
    onFilter: (String) -> Unit,
    onToggle: (String) -> Unit,
    menuActions: List<TvAppMenuAction>,
    header: TvAppSelectionHeader? = null
) {
    var showSearch by rememberSaveable { mutableStateOf(false) }
    val query = rememberTextFieldState()
    val toolbar = remember { PickerControl.entries.associateWith { FocusRequester() } }
    val back = toolbar.getValue(PickerControl.Back)
    val input = toolbar.getValue(PickerControl.Input)
    val editor = rememberTvTextFieldState(input, restoreEditing = true)
    val appFocus = rememberTvAppListFocus(apps)
    val visibleControls = PickerControl.visible(showSearch, query.text.isNotEmpty())
    val order = visibleControls.map(toolbar::getValue)
    val toolbarEntry = if (showSearch) input else back
    val moveToApps = { appFocus.requestAt(0) }
    val moveDown = { header?.entry?.requestFocus() ?: moveToApps() }
    var lastControl by rememberSaveable { mutableStateOf(PickerControl.Back) }
    var lastHeaderIndex by rememberSaveable { mutableIntStateOf(-1) }
    var lastPackage by rememberSaveable { mutableStateOf<String?>(null) }
    val restoreControl = remember { lastControl }
    val restoreHeader = remember { header?.controls?.getOrNull(lastHeaderIndex) }
    val restorePackage = remember { lastPackage }
    var restorePending by remember { mutableStateOf(!editor.isEditing) }

    fun closeSearch() {
        editor.finishEditing()
        query.clearText()
        showSearch = false
        back.requestFocus()
    }

    fun track(control: PickerControl) = Modifier.onFocusChanged {
        if (it.hasFocus) {
            lastControl = control
            lastHeaderIndex = -1
            lastPackage = null
        }
    }

    @Composable
    fun controlModifier(control: PickerControl) =
        track(control).dpadTopBarFocusNavigation(toolbar.getValue(control), order, moveDown)

    BackHandler(enabled = showSearch, onBack = ::closeSearch)
    LaunchedEffect(query) { snapshotFlow { query.text.toString() }.collect(onFilter) }
    LaunchedEffect(appFocus, loading) {
        if (restorePending && !(restorePackage != null && restorePackage !in appFocus.targets && loading)) {
            restorePending = false
            if (restoreHeader != null) {
                requestFocusWhenReady(restoreHeader, back)
            } else if (restorePackage?.let(appFocus::request) != true) {
                val target = restoreControl.takeIf { it in visibleControls } ?: PickerControl.Back
                requestFocusWhenReady(toolbar.getValue(target), back)
            }
        }
    }

    Scaffold(topBar = {
        Column(Modifier.topBarTraversal().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                TvIconButton(
                    painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back),
                    if (showSearch) ::closeSearch else onBack, controlModifier(PickerControl.Back), back,
                    contentDescription = stringResource(R.string.acc_back)
                )
                if (showSearch) {
                    Box(Modifier.weight(1f)) {
                        TvFormTextField(
                            label = stringResource(R.string.menu_item_search),
                            input = query,
                            editor = editor,
                            modifier = track(PickerControl.Input),
                            passiveModifier = Modifier.dpadTopBarFocusNavigation(input, order, moveDown),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                        )
                    }
                    if (query.text.isNotEmpty()) {
                        TvIconButton(
                            painterResource(android.R.drawable.ic_menu_close_clear_cancel), stringResource(R.string.action_clear),
                            { query.clearText(); input.requestFocus() },
                            controlModifier(PickerControl.Clear), toolbar.getValue(PickerControl.Clear)
                        )
                    }
                } else {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TvIconButton(
                        painterResource(R.drawable.ic_search_24dp), stringResource(R.string.menu_item_search),
                        { showSearch = true; editor.beginEditing() },
                        controlModifier(PickerControl.Search), toolbar.getValue(PickerControl.Search),
                        contentDescription = stringResource(R.string.acc_search)
                    )
                }
                val more = toolbar.getValue(PickerControl.More)
                PickerMenu(controlModifier(PickerControl.More), more, order[order.lastIndex - 1], menuActions)
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            header?.content?.invoke(back, toolbarEntry, moveToApps) {
                lastHeaderIndex = header.controls.indexOf(it)
                lastPackage = null
            }
        }
    }) { innerPadding ->
        TvAppList(
            apps, selection, appFocus, back,
            onMoveAboveList = { (header?.entry ?: toolbarEntry).requestFocus() },
            onAppFocused = { lastPackage = it; lastHeaderIndex = -1 },
            onToggle = onToggle,
            modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)
                .imePadding().padding(horizontal = 48.dp)
        )
    }
}

@Composable
private fun PickerMenu(
    modifier: Modifier,
    more: FocusRequester,
    previous: FocusRequester,
    actions: List<TvAppMenuAction>
) {
    var open by remember { mutableStateOf(false) }
    var returnTo by remember { mutableStateOf<FocusRequester?>(null) }
    val first = remember { FocusRequester() }
    fun close(target: FocusRequester = more) {
        returnTo = target
        open = false
    }
    LaunchedEffect(open, returnTo) {
        if (!open) returnTo?.let { requestFocusWhenReady(it); returnTo = null }
    }
    Box {
        TvIconButton(
            painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.action_more),
            { open = true }, modifier, more, contentDescription = stringResource(R.string.acc_more)
        )
        DropdownMenu(
            expanded = open, onDismissRequest = { close() },
            modifier = Modifier.dpadPopupHorizontalNavigation(onMovePrevious = { close(previous) }, onMoveNext = { close() })
        ) {
            actions.forEachIndexed { index, action ->
                DropdownMenuItem(
                    text = { Text(stringResource(action.label)) },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        .dpadFocusOutline(first.takeIf { index == 0 }),
                    onClick = { close(); action.run() }
                )
            }
            LaunchedEffect(Unit) { requestFocusWhenReady(first) }
        }
    }
}
