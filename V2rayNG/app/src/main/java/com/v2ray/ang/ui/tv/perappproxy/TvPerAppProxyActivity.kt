package com.v2ray.ang.ui.tv.perappproxy

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.tv.apppicker.TvAppMenuAction
import com.v2ray.ang.ui.tv.apppicker.TvAppSelectionHeader
import com.v2ray.ang.ui.tv.apppicker.TvAppSelectionScreen
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.vm.PerAppProxyViewModel

class TvPerAppProxyActivity : BaseComponentActivity() {
    private val viewModel: PerAppProxyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.loadApps()
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val selection by viewModel.blacklist.collectAsStateWithLifecycle()
        val enabled by viewModel.perAppProxyEnabled.collectAsStateWithLifecycle()
        val bypass by viewModel.bypassApps.collectAsStateWithLifecycle()
        val menu = remember {
            listOf(
                TvAppMenuAction(R.string.menu_item_select_all, viewModel::selectAll),
                TvAppMenuAction(R.string.menu_item_invert_selection, viewModel::invertSelection),
                TvAppMenuAction(R.string.menu_item_select_proxy_app, viewModel::selectProxyAppAuto),
                TvAppMenuAction(R.string.menu_item_import_proxy_app, viewModel::importProxyApp),
                TvAppMenuAction(R.string.menu_item_export_proxy_app, viewModel::exportProxyApp)
            )
        }
        val enableButton = remember { FocusRequester() }
        val bypassButton = remember { FocusRequester() }
        val infoButton = remember { FocusRequester() }
        val controls = remember { listOf(enableButton, bypassButton, infoButton) }
        var showInfo by rememberSaveable { mutableStateOf(false) }
        var restoreInfoFocus by remember { mutableStateOf(false) }

        TvAppSelectionScreen(
            title = stringResource(R.string.per_app_proxy_settings),
            apps = apps,
            loading = loading,
            selection = selection,
            onBack = ::finish,
            onFilter = viewModel::filterApps,
            onToggle = viewModel::toggle,
            menuActions = menu,
            header = TvAppSelectionHeader(controls) { back, up, moveToApps, onFocused ->
                @Composable
                fun navigation(target: FocusRequester) = Modifier
                    .onFocusChanged { if (it.isFocused) onFocused(target) }
                    .dpadOrderedFocusNavigation(target, controls, onBeforeFirst = { back.requestFocus() })
                    .dpadVerticalFocusNavigation(onMoveUp = { up.requestFocus() }, onMoveDown = moveToApps)

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPerAppSwitch(
                        stringResource(R.string.per_app_proxy_settings_enable), enabled, viewModel::setPerAppProxyEnabled,
                        enableButton, Modifier.weight(1f).then(navigation(enableButton))
                    )
                    TvPerAppSwitch(
                        stringResource(R.string.switch_bypass_apps_mode), bypass, viewModel::setBypassAppsEnabled,
                        bypassButton, Modifier.weight(1f).then(navigation(bypassButton))
                    )
                    TvIconButton(
                        painterResource(R.drawable.ic_about_24dp), stringResource(R.string.action_info), { showInfo = true },
                        modifier = navigation(infoButton), focusRequester = infoButton,
                        contentDescription = stringResource(R.string.acc_per_app_proxy_information)
                    )
                }
                HorizontalDivider(Modifier.padding(horizontal = 48.dp))
            }
        )
        if (showInfo) {
            TvPerAppInfoDialog {
                showInfo = false
                restoreInfoFocus = true
            }
        }
        LaunchedEffect(restoreInfoFocus) {
            if (restoreInfoFocus) {
                requestFocusWhenReady(infoButton)
                restoreInfoFocus = false
            }
        }
    }
}

@Composable
private fun TvPerAppSwitch(
    label: String, checked: Boolean, onChange: (Boolean) -> Unit, focus: FocusRequester, modifier: Modifier
) {
    Row(
        modifier.heightIn(min = 48.dp).dpadFocusOutline(focus, cornerRadius = 16.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
    }
}
