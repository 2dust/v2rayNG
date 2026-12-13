package com.v2ray.ang.ui.tv.backup

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.vm.BackupViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TvBackupActivity : HelperBaseComponentActivity() {
    private val viewModel: BackupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is BackupViewModel.BackupViewModelEvent.ShareFile -> shareFile(event.filePath)
                        BackupViewModel.BackupViewModelEvent.RestoreSuccess -> {
                            withContext(Dispatchers.IO) { SettingsManager.initApp(this@TvBackupActivity) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val loading by viewModel.isLoading.collectAsStateWithLifecycle()
        val config by viewModel.webDavConfig.collectAsStateWithLifecycle()
        TvBackupScreen(loading, config, onBack = ::finish, onBackup = ::backup, onRestore = ::restore,
            onShare = { viewModel.shareBackup(cacheDir, getString(R.string.app_name)) },
            onRepair = viewModel::cleanupProfileStorage, onSaveWebDav = viewModel::saveWebDavConfig)
    }

    private fun backup(location: TvBackupLocation) {
        val appName = getString(R.string.app_name)
        when (location) {
            TvBackupLocation.Local -> launchCreateDocument(viewModel.generateBackupFileName(appName)) { uri ->
                if (uri != null) viewModel.exportBackupToUri(cacheDir, appName, uri)
            }
            TvBackupLocation.WebDav -> viewModel.backupViaWebDav(cacheDir, appName)
        }
    }

    private fun restore(location: TvBackupLocation) {
        when (location) {
            TvBackupLocation.Local -> launchFileChooser { uri ->
                if (uri != null) viewModel.restoreFromUri(cacheDir, uri)
            }
            TvBackupLocation.WebDav -> viewModel.restoreViaWebDav(cacheDir)
        }
    }

    private fun shareFile(path: String) {
        val uri = FileProvider.getUriForFile(this, "${packageName}.cache", File(path))
        val share = Intent(Intent.ACTION_SEND).setType("application/zip")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_STREAM, uri)
        startActivity(Intent.createChooser(share, getString(R.string.title_configuration_share)))
    }
}
