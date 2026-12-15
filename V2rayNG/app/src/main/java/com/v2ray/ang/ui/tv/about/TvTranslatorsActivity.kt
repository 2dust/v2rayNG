package com.v2ray.ang.ui.tv.about

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.Contributor
import com.v2ray.ang.dto.TranslatorsCredit
import com.v2ray.ang.dto.TranslatorsParser
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.rememberLazyDpadFocus
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TvTranslatorsActivity : BaseComponentActivity() {
    @Composable
    override fun ScreenContent() {
        TvTranslatorsScreen(::finish)
    }
}

@Composable
private fun TvTranslatorsScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val credits = produceState<List<TranslatorsCredit>?>(null, app) {
        value = withContext(Dispatchers.IO) { TranslatorsParser.parse(Utils.readTextFromAssets(app, "translators.json")) }
    }.value ?: return
    val back = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val targets = remember(credits) { credits.map { credit -> List(credit.contributors.size) { FocusRequester() } } }
    val requestRow = rememberLazyDpadFocus(targets) { listState.scrollToItem(it) }
    // The bundled credits are static, and a contributor can appear in more than one language.
    var focusedCredit by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(targets) {
        val target = focusedCredit?.let { (group, row) -> targets.getOrNull(group)?.getOrNull(row) }
        if (target == null) requestFocusWhenReady(back) else requestRow(target)
    }

    TvInformationPage(
        stringResource(R.string.title_translators), back, onBack,
        onDown = { targets.firstOrNull()?.firstOrNull()?.let(requestRow) ?: false },
        onBackFocused = { focusedCredit = null }
    ) { padding ->
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding)
            .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {}),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(credits, key = { _, credit -> credit.language }) { group, credit ->
                val groupTargets = targets[group]
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(8.dp)) {
                        Text(credit.language, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                        credit.contributors.forEachIndexed { index, contributor ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                            val previous = groupTargets.getOrNull(index - 1) ?: targets.getOrNull(group - 1)?.lastOrNull()
                            val next = groupTargets.getOrNull(index + 1) ?: targets.getOrNull(group + 1)?.firstOrNull()
                            TvContributorRow(contributor, Modifier
                                .dpadVerticalFocusNavigation(onMoveUp = { previous?.let(requestRow) ?: back.requestFocus() },
                                    onMoveDown = { next?.let(requestRow) ?: true })
                                .onFocusChanged { if (it.isFocused) focusedCredit = group to index }
                                .dpadFocusOutline(groupTargets[index]))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvContributorRow(contributor: Contributor, modifier: Modifier) {
    val context = LocalContext.current
    val url = contributor.url
    val action = if (url == null) Modifier.focusable() else Modifier.dpadClickable { Utils.openUri(context, url) }
    Row(modifier.fillMaxWidth().then(action).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (url == null) Spacer(Modifier.size(20.dp))
        else Icon(painterResource(R.drawable.ic_github_24dp), contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(contributor.displayName ?: contributor.name, style = MaterialTheme.typography.bodyLarge,
            color = if (url != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}
