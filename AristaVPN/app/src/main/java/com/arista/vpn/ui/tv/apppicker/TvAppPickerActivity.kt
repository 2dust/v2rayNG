package com.arista.vpn.ui.tv.apppicker

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arista.vpn.R
import com.arista.vpn.ui.mobile.base.BaseComponentActivity
import com.arista.vpn.vm.AppPickerViewModel

class TvAppPickerActivity : BaseComponentActivity() {
    companion object {
        private const val EXTRA_SELECTED_PACKAGES = "selected_packages"

        internal fun createIntent(context: Context, selectedPackages: Collection<String>): Intent =
            Intent(context, TvAppPickerActivity::class.java).putStringArrayListExtra(EXTRA_SELECTED_PACKAGES, ArrayList(selectedPackages))

        internal fun getSelectedPackages(intent: Intent?): List<String> =
            intent?.getStringArrayListExtra(EXTRA_SELECTED_PACKAGES).orEmpty()
    }

    private val viewModel: AppPickerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.initialize(getSelectedPackages(intent))
        viewModel.loadApps()
    }

    override fun finish() {
        setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_SELECTED_PACKAGES, ArrayList(viewModel.getSelectedPackages())))
        super.finish()
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val selection by viewModel.selectedPackages.collectAsStateWithLifecycle()
        val menu = remember {
            listOf(
                TvAppMenuAction(R.string.menu_item_select_all, viewModel::selectAll),
                TvAppMenuAction(R.string.menu_item_invert_selection, viewModel::invertSelection)
            )
        }
        TvAppSelectionScreen(
            title = stringResource(R.string.routing_settings_process_select),
            apps = apps,
            loading = loading,
            selection = selection,
            onBack = ::finish,
            onFilter = viewModel::filterApps,
            onToggle = viewModel::toggleApp,
            menuActions = menu
        )
    }
}
