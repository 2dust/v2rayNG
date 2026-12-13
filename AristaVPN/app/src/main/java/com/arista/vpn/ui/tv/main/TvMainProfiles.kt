package com.arista.vpn.ui.tv.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arista.vpn.R
import com.arista.vpn.dto.GroupMapItem
import com.arista.vpn.dto.LocateTarget
import com.arista.vpn.ui.mobile.compose.colorConfigType
import com.arista.vpn.ui.mobile.compose.colorFabActive
import com.arista.vpn.ui.mobile.compose.colorPing
import com.arista.vpn.ui.mobile.compose.colorPingRed
import com.arista.vpn.ui.mobile.compose.verticalScrollbar
import com.arista.vpn.ui.mobile.main.MainAction
import com.arista.vpn.ui.mobile.main.MainUiState
import com.arista.vpn.ui.mobile.main.component.ServerGroupUiState
import com.arista.vpn.ui.mobile.main.component.ServerRowUiModel
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState

internal class TvProfileScrollState(val list: LazyListState, val grid: LazyGridState) {
    suspend fun reveal(index: Int, doubleColumn: Boolean) {
        if (doubleColumn) grid.scrollToItem(index, -grid.layoutInfo.viewportSize.height / 3)
        else list.scrollToItem(index, -list.layoutInfo.viewportSize.height / 3)
    }
}

@Composable
internal fun rememberTvProfileScrollState(): TvProfileScrollState {
    val list = rememberLazyListState()
    val grid = rememberLazyGridState()
    return remember(list, grid) { TvProfileScrollState(list, grid) }
}

@Composable
internal fun TvProfileGroupLayout(
    group: GroupMapItem,
    contentPadding: PaddingValues,
    onAction: (MainAction) -> Unit,
    headerModifier: Modifier,
    actionButton: @Composable (Int, String, Boolean, () -> Unit) -> Unit,
    content: @Composable (PaddingValues) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        content(contentPadding)
    }
}

/** Shares lazy list/grid mechanics and touch dragging, without owning a focus graph. */
@Composable
internal fun TvProfileCollection(
    group: GroupMapItem,
    groupState: ServerGroupUiState,
    uiState: MainUiState,
    scroll: TvProfileScrollState,
    contentPadding: PaddingValues,
    onAction: (MainAction) -> Unit,
    itemModifier: (String) -> Modifier,
    item: @Composable (Int, ServerRowUiModel, ReorderableCollectionItemScope?, Boolean) -> Unit
) {
    val rows = groupState.rows
    val canReorder = groupState.canReorder(group.id, uiState.searchQuery)
    val doubleColumn = uiState.doubleColumnDisplay
    LocateTargetEffect(uiState.locateTarget?.takeIf { it.groupId == group.id }, rows, doubleColumn, onAction) {
        scroll.reveal(it, doubleColumn)
    }
    fun move(from: Any?, to: Any?) {
        if (from is String && to is String) onAction(MainAction.MoveServer(group.id, from, to))
    }

    if (doubleColumn) {
        val state = if (canReorder) rememberReorderableLazyGridState(scroll.grid) { from, to -> move(from.key, to.key) } else null
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = scroll.grid,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(scroll.grid),
            contentPadding = contentPadding
        ) {
            itemsIndexed(rows, key = { _, row -> row.guid }) { index, row ->
                if (state == null) {
                    item(index, row, null, false)
                } else {
                    ReorderableItem(state, key = row.guid, modifier = itemModifier(row.guid)) { dragging ->
                        item(index, row, this, dragging)
                    }
                }
            }
        }
    } else {
        val state = if (canReorder) rememberReorderableLazyListState(scroll.list) { from, to -> move(from.key, to.key) } else null
        LazyColumn(
            state = scroll.list,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(scroll.list),
            contentPadding = contentPadding
        ) {
            itemsIndexed(rows, key = { _, row -> row.guid }) { index, row ->
                if (state == null) {
                    item(index, row, null, false)
                } else {
                    ReorderableItem(state, key = row.guid, modifier = itemModifier(row.guid)) { dragging ->
                        item(index, row, this, dragging)
                    }
                }
            }
        }
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?, rows: List<ServerRowUiModel>, doubleColumn: Boolean,
    onAction: (MainAction) -> Unit, reveal: suspend (Int) -> Unit
) {
    if (target == null) return
    LaunchedEffect(target, rows, doubleColumn) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        reveal(index)
        onAction(MainAction.LocateHandled(target))
    }
}

internal enum class ProfileRowAction(val icon: Int, val label: Int, val description: Int = label) {
    More(R.drawable.ic_more_vert_24dp, R.string.action_more, R.string.acc_more),
    Share(R.drawable.ic_share_24dp, R.string.title_configuration_share),
    Edit(R.drawable.ic_edit_24dp, R.string.menu_item_edit_config, R.string.acc_edit),
    Delete(R.drawable.ic_delete_24dp, R.string.menu_item_del_config, R.string.acc_delete)
}

internal val singleColumnProfileActions = listOf(ProfileRowAction.Share, ProfileRowAction.Edit, ProfileRowAction.Delete)
internal val gridProfileActions = listOf(ProfileRowAction.More)

internal fun profileReturnAction(action: ProfileRowAction, doubleColumn: Boolean): ProfileRowAction = when {
    doubleColumn -> ProfileRowAction.More
    action == ProfileRowAction.More -> ProfileRowAction.Edit
    else -> action
}

@Composable
internal fun TvProfileRowLayout(
    model: ServerRowUiModel,
    selected: Boolean,
    interaction: Modifier,
    decoration: Modifier,
    showSelectionMarker: Boolean,
    actions: @Composable RowScope.() -> Unit,
    details: @Composable () -> Unit
) {
    val direction = LocalLayoutDirection.current
    val selectedDescription = if (selected) stringResource(R.string.acc_selected_server) else null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { if (selectedDescription != null) stateDescription = selectedDescription }
            .then(decoration)
            .drawBehind {
                if (showSelectionMarker) {
                    val width = 4.dp.toPx()
                    val verticalInset = 10.dp.toPx()
                    val startInset = 6.dp.toPx()
                    val x = if (direction == LayoutDirection.Rtl) size.width - startInset - width else startInset
                    drawRect(
                        color = colorFabActive, topLeft = Offset(x, verticalInset),
                        size = Size(width, (size.height - verticalInset * 2).coerceAtLeast(0f))
                    )
                }
            }
            .then(interaction)
    ) {
        Spacer(Modifier.width(10.dp))
        Column(Modifier
            .weight(1f)
            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    model.remarks, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Paragraph),
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                actions()
            }
            details()
        }
    }
}

@Composable
internal fun RowScope.TvProfileAddress(model: ServerRowUiModel) {
    SubscriptionBadge(model.subscriptionBadge)
    if (model.subscriptionBadge.isNotBlank()) Spacer(Modifier.width(8.dp))
    Text(
        model.statistics, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun TvProfileType(type: String) {
    Text(
        type, style = MaterialTheme.typography.bodySmall, color = colorConfigType,
        maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun SubscriptionBadge(text: String) {
    if (text.isBlank()) return
    Box(
        Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        contentAlignment = Alignment.Center
    ) {
        Text(text.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun TvProfileTestResult(delayMillis: Long) {
    Text(
        if (delayMillis == 0L) "" else stringResource(R.string.server_test_delay_value, delayMillis),
        style = MaterialTheme.typography.bodySmall,
        color = if (delayMillis < 0L) colorPingRed else colorPing,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
