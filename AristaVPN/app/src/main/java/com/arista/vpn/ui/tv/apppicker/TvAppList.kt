package com.arista.vpn.ui.tv.apppicker

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.arista.vpn.R
import com.arista.vpn.dto.AppInfo
import com.arista.vpn.ui.tv.compose.dpadFocusOutline
import com.arista.vpn.ui.tv.compose.dpadVerticalFocusNavigation
import com.arista.vpn.ui.tv.compose.rememberDpadFocusTargets
import com.arista.vpn.ui.tv.compose.rememberLazyDpadFocus
import com.arista.vpn.util.AppIconFetcher

internal class TvAppListFocus(
    val scroll: LazyListState,
    private val packages: List<String>,
    val targets: Map<String, FocusRequester>,
    private val requestFocus: (FocusRequester) -> Boolean
) {
    fun request(packageName: String): Boolean = targets[packageName]?.let(requestFocus) == true
    fun requestAt(index: Int): Boolean = packages.getOrNull(index)?.let(::request) == true
}

@Composable
internal fun rememberTvAppListFocus(apps: List<AppInfo>): TvAppListFocus {
    val scroll = rememberLazyListState()
    val packages = remember(apps) { apps.map { it.packageName } }
    val targets = rememberDpadFocusTargets(packages) { FocusRequester() }
    val rows = remember(targets) { packages.map { listOf(targets.getValue(it)) } }
    val request = rememberLazyDpadFocus(rows) { scroll.scrollToItem(it) }
    return remember(scroll, packages, targets, request) { TvAppListFocus(scroll, packages, targets, request) }
}

@Composable
internal fun TvAppList(
    apps: List<AppInfo>,
    selection: Set<String>,
    focus: TvAppListFocus,
    back: FocusRequester,
    onMoveAboveList: () -> Boolean,
    onAppFocused: (String) -> Unit,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val iconFetcher = remember(context) { AppIconFetcher.Factory(context) }
    LazyColumn(modifier = modifier, state = focus.scroll) {
        itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
            val id = app.packageName
            val checked = id in selection
            val icon = remember(context, id) {
                ImageRequest.Builder(context).data("appicon:$id").fetcherFactory(iconFetcher).build()
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    .onFocusChanged { if (it.isFocused) onAppFocused(id) }
                    .focusProperties { start = back; end = FocusRequester.Cancel }
                    .dpadVerticalFocusNavigation(
                        onMoveUp = { if (index == 0) onMoveAboveList() else focus.requestAt(index - 1) },
                        onMoveDown = { index == apps.lastIndex || focus.requestAt(index + 1) }
                    )
                    .dpadFocusOutline(focus.targets.getValue(id))
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle(id) })
                    .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = icon,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(40.dp),
                    contentScale = ContentScale.Fit,
                    error = painterResource(R.drawable.ic_image_24dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(app.appName, style = MaterialTheme.typography.bodyLarge)
                    Text(id, Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                Checkbox(checked, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}
