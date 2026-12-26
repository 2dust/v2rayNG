package com.v2ray.ang.ui.tv.updates

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.topBarTraversal
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadClickable
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.CheckUpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TvCheckUpdateActivity : BaseComponentActivity() {
    private val viewModel: CheckUpdateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) viewModel.checkForUpdates()
    }

    @Composable
    override fun ScreenContent() {
        TvCheckUpdateScreen(
            viewModel = viewModel,
            onBack = ::finish,
            onOpenDownload = { Utils.openUri(this, it) }
        )
    }
}

private enum class UpdateControl { Back, PreRelease, Check }

@Composable
private fun TvCheckUpdateScreen(
    viewModel: CheckUpdateViewModel, onBack: () -> Unit, onOpenDownload: (String) -> Unit
) {
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val checkPreRelease by viewModel.checkPreRelease.collectAsStateWithLifecycle()
    val showDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val update = viewModel.updateResult.collectAsStateWithLifecycle().value
    val version by produceState("", viewModel) { value = withContext(Dispatchers.IO) { viewModel.versionText } }
    val targets = remember { UpdateControl.entries.associateWith { FocusRequester() } }
    val back = targets.getValue(UpdateControl.Back)
    val preRelease = targets.getValue(UpdateControl.PreRelease)
    val check = targets.getValue(UpdateControl.Check)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var returnTo by rememberSaveable { mutableStateOf(UpdateControl.Back) }

    fun Modifier.track(control: UpdateControl) = onFocusChanged {
        if (it.isFocused && windowFocused && !showDialog) returnTo = control
    }

    LaunchedEffect(windowFocused, showDialog) {
        if (windowFocused && !showDialog) requestFocusWhenReady(targets.getValue(returnTo), back)
    }

    val title = stringResource(R.string.update_check_for_update)
    Scaffold(topBar = {
        Column(Modifier.topBarTraversal()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                TvIconButton(
                    painterResource(R.drawable.ic_tv_arrow_back_24dp), stringResource(R.string.action_back), onBack,
                    Modifier.track(UpdateControl.Back)
                        .dpadVerticalFocusNavigation(onMoveUp = { true }, onMoveDown = { preRelease.requestFocus() }),
                    back, contentDescription = stringResource(R.string.acc_back)
                )
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            if (isLoading) {
                val checking = stringResource(R.string.update_checking_for_update)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = checking })
            }
        }
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).track(UpdateControl.PreRelease)
                    .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {})
                    .dpadVerticalFocusNavigation(onMoveUp = { back.requestFocus() }, onMoveDown = { check.requestFocus() })
                    .dpadFocusOutline(preRelease)
                    .toggleable(checkPreRelease, role = Role.Switch, onValueChange = viewModel::toggleCheckPreRelease)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(R.drawable.ic_source_code_24dp), contentDescription = null)
                Text(stringResource(R.string.update_check_pre_release), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checkPreRelease, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).track(UpdateControl.Check)
                    .dpadLogicalHorizontalNavigation(onMovePrevious = { back.requestFocus() }, onMoveNext = {})
                    .dpadVerticalFocusNavigation(onMoveUp = { preRelease.requestFocus() }, onMoveDown = { true })
                    .dpadFocusOutline(check).dpadClickable {
                        // Keep the row focused while checking; do not start a second request.
                        if (!viewModel.isLoading.value) viewModel.checkForUpdates()
                    }.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(R.drawable.ic_check_update_24dp), contentDescription = null)
                Text(title, style = MaterialTheme.typography.bodyLarge)
            }
            if (version.isNotEmpty()) {
                Text(version, Modifier.align(Alignment.CenterHorizontally).padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    val url = update?.downloadUrl
    if (showDialog && !url.isNullOrBlank()) {
        TvReleaseNotesDialog(update, onDismiss = viewModel::dismissUpdateDialog) {
            viewModel.dismissUpdateDialog()
            onOpenDownload(url)
        }
    }
}
