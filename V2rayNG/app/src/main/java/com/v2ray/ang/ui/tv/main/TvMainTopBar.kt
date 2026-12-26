package com.v2ray.ang.ui.tv.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.colorFabActive
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.component.ImportMenuAction
import com.v2ray.ang.ui.mobile.main.component.MainMoreMenuAction
import com.v2ray.ang.ui.tv.compose.DpadHorizontalDirection
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvTopBarSearchField
import com.v2ray.ang.ui.tv.compose.adjacentDpadFocusTarget
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadPopupHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState

internal val tvMoreMenuActions = MainMoreMenuAction.entries - setOf(MainMoreMenuAction.RestartService, MainMoreMenuAction.DeleteAll, MainMoreMenuAction.UpdateSubscriptionsMore)

internal enum class TvToolbarAction {
    Start, Test, Search, Add, Restart, More;

    companion object {
        fun visible(isRunning: Boolean) = entries.filter { isRunning || it != Test }
    }
}

internal class TvMainTopBarFocus {
    private val targets = TvToolbarAction.entries.associateWith { FocusRequester() }
    val start get() = get(TvToolbarAction.Start)
    operator fun get(action: TvToolbarAction) = targets.getValue(action)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun TvMainTopBar(
    isLoading: Boolean,
    isRunning: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    focusRequesters: TvMainTopBarFocus,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    onSearchOpen: () -> Unit,
    onOpenDrawer: () -> Unit,
    onMoveDown: () -> Boolean,
    onAction: (MainAction) -> Unit,
    onBulkDelete: (TvBulkDeleteTarget) -> Unit
) {
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxMenuHeight = windowHeight - statusBarHeight - navBarHeight - 20.dp
    val moveDownModifier = Modifier.dpadVerticalFocusNavigation(onMoveUp = { false }, onMoveDown = onMoveDown)
    val actions = remember(isRunning) { TvToolbarAction.visible(isRunning) }
    val focusOrder = remember(actions, focusRequesters) { actions.map(focusRequesters::get) }

    @Composable
    fun MenuButton(
        icon: Painter,
        label: String,
        focusRequester: FocusRequester,
        content: @Composable ColumnScope.(close: () -> Unit) -> Unit
    ) {
        var expanded by remember { mutableStateOf(false) }
        val scrollState = rememberScrollState()
        val close = { expanded = false }
        fun closeAndMove(direction: DpadHorizontalDirection) {
            close()
            adjacentDpadFocusTarget(focusRequester, focusOrder, direction)?.requestFocus()
                ?: focusRequester.requestFocus()
        }
        Box(Modifier.wrapContentSize(Alignment.TopEnd)) {
            TvIconButton(
                icon, label, { expanded = true },
                focusRequester = focusRequester,
                modifier = moveDownModifier.dpadOrderedFocusNavigation(focusRequester, focusOrder)
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = close,
                scrollState = scrollState,
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .heightIn(max = maxMenuHeight)
                    .dpadPopupHorizontalNavigation(
                        onMovePrevious = { closeAndMove(DpadHorizontalDirection.Previous) },
                        onMoveNext = { closeAndMove(DpadHorizontalDirection.Next) }
                    )
                    .verticalScrollbar(scrollState)
            ) { content(close) }
        }
    }

    val searchInputFocus = remember { FocusRequester() }
    val searchClearFocus = remember { FocusRequester() }
    // While searching, Back takes Start's place and the normal toolbar actions are hidden.
    val searchFocusOrder = if (searchQuery.isEmpty()) listOf(focusRequesters.start, searchInputFocus)
    else listOf(focusRequesters.start, searchInputFocus, searchClearFocus)
    Column(Modifier.topBarTraversal()) {
        TopAppBar(
            modifier = Modifier.padding(horizontal = 48.dp, vertical = 12.dp),
            title = {
                if (showSearch) {
                    val editor = rememberTvTextFieldState(searchInputFocus)
                    LaunchedEffect(editor) { editor.beginEditing() }
                    TvTopBarSearchField(searchQuery, onSearchQueryChange, editor, searchClearFocus, searchFocusOrder, onMoveDown)
                } else {
                    Box(modifier = Modifier.height(48.dp), contentAlignment = Alignment.CenterStart) {
                        AppBrandTitle(
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 40.sp, lineHeight = 48.sp)
                        )
                    }
                }
            },
            navigationIcon = {
                if (showSearch) {
                    TvIconButton(
                        icon = painterResource(R.drawable.ic_tv_arrow_back_24dp),
                        label = stringResource(R.string.action_back),
                        contentDescription = stringResource(R.string.acc_back),
                        onClick = onSearchClose,
                        focusRequester = focusRequesters.start,
                        modifier = Modifier.dpadTopBarFocusNavigation(focusRequesters.start, searchFocusOrder, onMoveDown)
                    )
                }
            },
            actions = {
                if (!showSearch) {
                    actions.forEach { action ->
                        key(action) {
                            val focus = focusRequesters[action]
                            when (action) {
                                TvToolbarAction.Start -> TvIconButton(
                                    icon = painterResource(if (isRunning) R.drawable.ic_stop_24dp else R.drawable.ic_play_24dp),
                                    label = stringResource(if (isRunning) R.string.action_stop_service else R.string.tasker_start_service),
                                    onClick = { onAction(MainAction.ToggleService) },
                                    focusRequester = focus,
                                    modifier = moveDownModifier.dpadOrderedFocusNavigation(focus, focusOrder, onBeforeFirst = onOpenDrawer),
                                    containerColor = if (isRunning) colorFabActive else Color.Transparent,
                                    contentColor = if (isRunning) Color.White else null
                                )

                                TvToolbarAction.Test -> TvIconButton(
                                    painterResource(R.drawable.ic_stopwatch_24dp), stringResource(R.string.connection_test_pending),
                                    { onAction(MainAction.TestCurrentServer) },
                                    moveDownModifier.dpadOrderedFocusNavigation(focus, focusOrder), focus
                                )

                                TvToolbarAction.Search -> TvIconButton(
                                    painterResource(R.drawable.ic_search_24dp), stringResource(R.string.menu_item_search),
                                    onSearchOpen, moveDownModifier.dpadOrderedFocusNavigation(focus, focusOrder), focus
                                )

                                TvToolbarAction.Add -> MenuButton(
                                    painterResource(R.drawable.ic_add_24dp), stringResource(R.string.menu_item_add_config), focus
                                ) { close ->
                                    ImportMenuAction.entries.forEach { item -> TvMenuItem(item.labelRes) { close(); onAction(item.action) } }
                                }

                                TvToolbarAction.Restart -> TvIconButton(
                                    painterResource(R.drawable.ic_restore_24dp), stringResource(R.string.title_service_restart),
                                    { onAction(MainAction.RestartService) },
                                    moveDownModifier.dpadOrderedFocusNavigation(focus, focusOrder), focus
                                )

                                TvToolbarAction.More -> MenuButton(
                                    painterResource(R.drawable.ic_more_vert_24dp), stringResource(R.string.action_more), focus
                                ) { close ->
                                    tvMoreMenuActions.forEach { item ->
                                        TvMenuItem(item.labelRes) { close(); item.dispatch(onAction, onBulkDelete) }
                                    }
                                    TvMenuItem(R.string.action_exit) { close(); onAction(MainAction.Exit) }
                                }
                            }
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface
            )
        )
        AnimatedVisibility(isLoading, enter = expandVertically(), exit = shrinkVertically()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun TvMenuItem(labelRes: Int, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(labelRes)) },
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .dpadFocusOutline(cornerRadius = 10.dp),
        onClick = onClick
    )
}

private fun MainMoreMenuAction.dispatch(onAction: (MainAction) -> Unit, onBulkDelete: (TvBulkDeleteTarget) -> Unit) {
    when (this) {
        MainMoreMenuAction.RestartService, MainMoreMenuAction.DeleteAll, MainMoreMenuAction.UpdateSubscriptionsMore -> Unit // Not shown in the TV menu.
        MainMoreMenuAction.DeleteDuplicate -> onBulkDelete(TvBulkDeleteTarget.Duplicate)
        MainMoreMenuAction.DeleteInvalid -> onBulkDelete(TvBulkDeleteTarget.Invalid)
        MainMoreMenuAction.ExportAll -> onAction(MainAction.ExportAll)
        MainMoreMenuAction.LocateSelected -> onAction(MainAction.LocateSelectedServer)
        MainMoreMenuAction.SortByTestResults -> onAction(MainAction.SortByTestResults)
        MainMoreMenuAction.TestAll -> onAction(MainAction.TestAllServers)
        MainMoreMenuAction.TestAllRealPing -> onAction(MainAction.TestRealAllServers)
        MainMoreMenuAction.UpdateSubscriptions -> onAction(MainAction.UpdateSubscriptions)
    }
}
