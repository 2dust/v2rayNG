package com.v2ray.ang.ui.tv.routing

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.enums.RoutingType
import com.v2ray.ang.ui.mobile.RoutingEditActivity
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.vm.RoutingSettingsViewModel
import kotlinx.coroutines.launch

class TvRoutingSettingActivity : HelperBaseComponentActivity() {
    private val viewModel: RoutingSettingsViewModel by viewModels()
    private var editorNavigation by mutableStateOf(RoutingEditorNavigation.Idle)
    private val editorLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        editorNavigation = RoutingEditorNavigation.Returned
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadInBackground()
    }

    @Composable
    override fun ScreenContent() {
        val rules by viewModel.rulesetsFlow.collectAsStateWithLifecycle()
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val strategy by viewModel.domainStrategy.collectAsStateWithLifecycle()
        TvRoutingSettingScreen(rules, loading, strategy, editorNavigation, { editorNavigation = RoutingEditorNavigation.Idle }, ::dispatch)
    }

    private fun dispatch(action: TvRoutingListAction) {
        when (action) {
            TvRoutingListAction.Back -> finish()
            TvRoutingListAction.Add -> afterEdits { openEditor(null) }
            is TvRoutingListAction.Edit -> afterEdits { openEditor(action.id) }
            is TvRoutingListAction.Enable -> viewModel.setRuleEnabled(action.id, action.enabled)
            is TvRoutingListAction.Delete -> viewModel.removeRule(action.id)
            is TvRoutingListAction.Move -> viewModel.moveRule(action.id, action.offset)
            is TvRoutingListAction.Strategy -> viewModel.setDomainStrategy(action.value)
            is TvRoutingListAction.Preset -> afterEdits { viewModel.importPredefined(action.preset.type) }
            TvRoutingListAction.ImportClipboard -> afterEdits { viewModel.importFromClipboard() }
            TvRoutingListAction.ExportClipboard -> afterEdits { viewModel.exportToClipboard() }
            TvRoutingListAction.ImportQrCode -> afterEdits {
                launchQRCodeScanner { result -> if (result != null) viewModel.importRulesets(result) }
            }
        }
    }

    private fun afterEdits(action: () -> Unit) {
        if (viewModel.isLoading.value) return
        lifecycleScope.launch {
            viewModel.awaitRuleEdits()
            if (!viewModel.isLoading.value && !isFinishing) action()
        }
    }

    private fun openEditor(id: String?) {
        if (editorNavigation == RoutingEditorNavigation.Editing) return
        val editor = Intent(this, RoutingEditActivity::class.java)
        if (id != null) {
            // Adapt to the existing editor contract here; list actions use stable rule IDs.
            val position = viewModel.editablePosition(id)
            if (position < 0) return
            editor.putExtra("position", position)
        }
        editorNavigation = RoutingEditorNavigation.Editing
        editorLauncher.launch(editor)
    }
}

internal enum class RoutingEditorNavigation { Idle, Editing, Returned }

internal sealed interface TvRoutingListAction {
    data object Back : TvRoutingListAction
    data object Add : TvRoutingListAction
    data class Edit(val id: String) : TvRoutingListAction
    data class Enable(val id: String, val enabled: Boolean) : TvRoutingListAction
    data class Delete(val id: String) : TvRoutingListAction
    data class Move(val id: String, val offset: Int) : TvRoutingListAction
    data class Strategy(val value: String) : TvRoutingListAction
    data class Preset(val preset: TvRoutingPreset) : TvRoutingListAction
    data object ImportClipboard : TvRoutingListAction
    data object ImportQrCode : TvRoutingListAction
    data object ExportClipboard : TvRoutingListAction
}

internal enum class TvRoutingPreset(val type: RoutingType, @StringRes val label: Int) {
    ChinaWhitelist(RoutingType.WHITE, R.string.routing_preset_china_whitelist),
    ChinaBlacklist(RoutingType.BLACK, R.string.routing_preset_china_blacklist),
    Global(RoutingType.GLOBAL, R.string.routing_preset_global),
    IranWhitelist(RoutingType.WHITE_IRAN, R.string.routing_preset_iran_whitelist),
    RussiaWhitelist(RoutingType.WHITE_RUSSIA, R.string.routing_preset_russia_whitelist)
}
