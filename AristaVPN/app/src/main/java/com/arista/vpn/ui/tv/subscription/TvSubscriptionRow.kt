package com.arista.vpn.ui.tv.subscription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arista.vpn.R
import com.arista.vpn.dto.entities.SubscriptionItem
import com.arista.vpn.extension.toTrafficString
import com.arista.vpn.ui.tv.compose.DpadReorderItem
import com.arista.vpn.ui.tv.compose.TvIconButton
import com.arista.vpn.ui.tv.compose.TvListRowSwitch
import com.arista.vpn.ui.tv.compose.dpadLongPressToMove
import com.arista.vpn.ui.tv.compose.tvListRowDecoration
import com.arista.vpn.util.Utils

@Composable
internal fun TvSubscriptionRow(
    group: SubscriptionItem, controls: Set<SubscriptionControl>,
    navigation: @Composable (SubscriptionControl) -> Modifier, movement: DpadReorderItem,
    onEdit: (SubscriptionControl) -> Unit, onRefresh: () -> Unit, onShare: () -> Unit,
    onDelete: () -> Unit, onEnable: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().tvListRowDecoration(focused, movement.state.isMoving(movement.key)).padding(end = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (control in controls) key(control) {
                val modifier = navigation(control)
                when (control) {
                    SubscriptionControl.Group -> Box(Modifier.weight(1f).heightIn(min = 56.dp).then(modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics(mergeDescendants = true) { contentDescription = group.remarks }
                        .dpadLongPressToMove(movement, onClick = { onEdit(control) }).padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(Modifier.align(Alignment.CenterStart).clearAndSetSemantics {}) {
                            Text(group.remarks, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (group.url.isNotBlank()) {
                                Text(group.url, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    SubscriptionControl.Refresh -> TvIconButton(painterResource(R.drawable.ic_refresh_24dp),
                        stringResource(R.string.title_sub_update), onRefresh, modifier)
                    SubscriptionControl.Share -> TvIconButton(painterResource(R.drawable.ic_share_24dp),
                        stringResource(R.string.action_share), onShare, modifier,
                        contentDescription = stringResource(R.string.acc_share_subscription))
                    SubscriptionControl.Edit -> TvIconButton(painterResource(R.drawable.ic_edit_24dp),
                        stringResource(R.string.action_edit), { onEdit(control) }, modifier,
                        contentDescription = stringResource(R.string.acc_edit))
                    SubscriptionControl.Delete -> TvIconButton(painterResource(R.drawable.ic_delete_24dp),
                        stringResource(R.string.action_delete), onDelete, modifier,
                        contentDescription = stringResource(R.string.acc_delete))
                    SubscriptionControl.Enable -> TvListRowSwitch(stringResource(R.string.sub_setting_enable), group.enabled, onEnable, modifier)
                    else -> Unit
                }
            }
        }
        TvSubscriptionMetadata(group)
    }
}

@Composable
private fun TvSubscriptionMetadata(group: SubscriptionItem) {
    val timestamp = remember(group.lastUpdated) { Utils.formatTimestamp(group.lastUpdated) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.bodySmall
        group.usageInfo?.let { usage ->
            val total = if (usage.total > 0) usage.total.toTrafficString() else stringResource(R.string.sub_info_unlimited)
            Text(stringResource(R.string.sub_info_traffic, usage.used.toTrafficString(), total),
                Modifier.weight(1f), color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(timestamp, color = color, style = style, maxLines = 1)
    }
}
