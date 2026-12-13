package com.arista.vpn.ui.tv.assets

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.arista.vpn.AppConfig
import com.arista.vpn.R
import com.arista.vpn.dto.entities.AssetUrlItem
import com.arista.vpn.handler.MmkvManager
import com.arista.vpn.ui.mobile.base.BaseComponentActivity
import com.arista.vpn.util.LogUtil
import com.arista.vpn.util.Utils
import com.arista.vpn.vm.UserAssetUrlViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class TvUserAssetUrlActivity : BaseComponentActivity() {
    private val viewModel: UserAssetUrlViewModel by viewModels()
    private val assetId by lazy { intent.getStringExtra(EXTRA_ASSET_ID).orEmpty() }
    private val extDir by lazy { File(Utils.userAssetPath(this)) }
    private var initial by mutableStateOf<AssetUrlItem?>(null)
    private var writeJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scannedUrl = intent.getStringExtra(EXTRA_SCANNED_URL)
        lifecycleScope.launch {
            initial = withContext(Dispatchers.IO) {
                MmkvManager.decodeAsset(assetId) ?: scannedUrl?.let { AssetUrlItem(remarks = File(it).name, url = it) } ?: AssetUrlItem()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        UserAssetUrlViewModel.UserAssetUrlViewModelEvent.SaveSuccess,
                        UserAssetUrlViewModel.UserAssetUrlViewModelEvent.DeleteSuccess -> finish()
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val source = initial
        if (source == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return
        }
        TvUserAssetUrlScreen(source, assetId.isNotEmpty(), ::finish,
            onSave = { remarks, url -> writeAsset("save") { viewModel.saveAssetUrl(assetId, remarks, url, extDir) } },
            onDelete = { writeAsset("delete") { viewModel.deleteAssetUrl(assetId) } })
    }

    private fun writeAsset(operation: String, write: () -> Unit) {
        if (writeJob?.isActive == true) return
        writeJob = lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Asset editor: $operation failed (asset=$assetId)", e)
                viewModel.toastError(R.string.toast_failure)
            }
        }
    }

    companion object {
        internal const val EXTRA_ASSET_ID = "assetId"
        internal const val EXTRA_SCANNED_URL = "ASSET_URL_QRCODE"
    }
}
