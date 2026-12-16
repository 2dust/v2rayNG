package com.v2ray.ang.ui.tv.server

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.ui.tv.compose.DpadReorderItem
import com.v2ray.ang.ui.tv.compose.TvDeleteConfirmDialog
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvSearchableOptionsDialog
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLongPressToMove
import com.v2ray.ang.ui.tv.compose.rememberDpadFocusTargets
import com.v2ray.ang.ui.tv.compose.rememberSyncedDpadReorderState
import com.v2ray.ang.ui.tv.compose.tvListRowDecoration
import com.v2ray.ang.ui.tv.compose.verticalDpadReorderTarget
import com.v2ray.ang.vm.ServerViewModel
import java.util.UUID

private const val ADD = "add"

// Remarks are not row keys: a chain may visit the same profile more than once.
private data class Member(val name: String, val id: String = UUID.randomUUID().toString()) {
    val removeId get() = "remove:$id"
}

private val membersSaver = listSaver<List<Member>, String>(
    save = { rows -> rows.flatMap { listOf(it.name, it.id) } },
    restore = { values -> values.chunked(2).map { Member(it[0], it[1]) } }
)

@Composable
internal fun TvProxyChainEditor(
    group: ServerViewModel.GroupSource, busy: Boolean, onBack: () -> Unit,
    onSave: (ProfileItem) -> Unit, onDelete: (() -> Unit)?
) {
    val profile = group.profile
    var members by rememberSaveable(stateSaver = membersSaver) {
        val names = profile.proxyChainProfileList?.map(String::trim)?.filter(String::isNotEmpty) ?: listOf("", "")
        mutableStateOf(names.map { Member(it) })
    }
    val ids = members.map { it.id }
    val scrolling = rememberDpadFocusTargets(ids) { BringIntoViewRequester() }
    val reorder = rememberSyncedDpadReorderState(ids) { id, _ -> scrolling[id]?.bringIntoView() }
    BackHandler(reorder.isMoving, onBack = reorder::cancelInteraction)

    fun save(name: String) {
        val values = members.map { it.name }
        onSave(profile.copy(remarks = name, proxyChainProfileList = values, description = values.joinToString(" -> ")))
    }

    TvGroupLayout(profile, ids + ADD, members.map { it.removeId }, busy, onBack, ::save, onDelete) { focus ->
        val pick = stringResource(R.string.server_proxy_chain_member_unselected)
        members.forEachIndexed { index, row ->
            key(row.id) {
                val moving = reorder.isMoving(row.id)
                val drag = DpadReorderItem(reorder, row.id, index, members.size, ::verticalDpadReorderTarget) { from, to ->
                    members = members.toMutableList().apply { add(to, removeAt(from)) }
                }
                fun remove() {
                    val next = members.getOrNull(index + 1) ?: members.getOrNull(index - 1)
                    members = members.filterNot { it.id == row.id }
                    focus.dismiss(next?.id ?: ADD)
                }
                Row(Modifier.fillMaxWidth().zIndex(if (moving) 1f else 0f)
                    .bringIntoViewRequester(scrolling.getValue(row.id)).tvListRowDecoration(focused = false, moving = moving)
                    .padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).then(focus.track(row.id)).then(focus.row(row.id, row.removeId))
                        .dpadFocusOutline(focus[row.id], showFocus = !moving)
                        .dpadLongPressToMove(drag, enabled = !busy) { focus.open(row.id) }
                        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name.ifEmpty { pick }, Modifier.weight(1f))
                        Icon(painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null)
                    }
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.action_delete),
                        { if (row.name.isEmpty()) remove() else focus.open(row.removeId) },
                        focus.track(row.removeId).focusProperties {
                            start = focus[row.id]
                            up = focus[members.getOrNull(index - 1)?.removeId ?: REMARKS]
                            down = focus[members.getOrNull(index + 1)?.removeId ?: ADD]
                        },
                        focus[row.removeId], enabled = !busy, contentDescription = stringResource(R.string.acc_remove))
                }
                when (focus.dialog) {
                    row.id -> TvSearchableOptionsDialog(pick, group.selectableRemarks, row.name,
                        onChoose = { selected ->
                            members = members.toMutableList().apply { set(index, row.copy(name = selected)) }
                            focus.dismiss(row.id)
                        }, onDismiss = { focus.dismiss(row.id) })
                    row.removeId -> TvDeleteConfirmDialog(stringResource(R.string.confirm_delete_proxy_chain_member),
                        onConfirm = ::remove, onDismiss = { focus.dismiss(row.removeId) }, itemName = row.name)
                }
            }
        }
        OutlinedButton(onClick = {
            val member = Member("")
            members = members + member
            focus.dismiss(member.id)
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(focus.track(ADD)).then(focus.row(ADD)).dpadFocusOutline(focus[ADD], 24.dp),
            shape = RoundedCornerShape(24.dp)) {
            Text(stringResource(R.string.tv_add_chain_member))
        }
    }
}
