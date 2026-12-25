package com.v2ray.ang.ui.tv.assets

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.helper.FileChooserHelper
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.tv.scanner.TvQrScanContract
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.UserAssetViewModel
import java.io.File

class TvUserAssetActivity : BaseComponentActivity() {
    private val viewModel: UserAssetViewModel by viewModels()
    private val extDir by lazy { File(Utils.userAssetPath(this)) }
    private val files = FileChooserHelper(this, onFileSelected = { viewModel.importLocalAsset(it, extDir) })
    private val qrScanner = registerForActivityResult(TvQrScanContract()) { url ->
        if (url != null) {
            if (Utils.isValidUrl(url)) openSourceEditor(scannedUrl = url)
            else toast(R.string.toast_invalid_url)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload(extDir)
    }

    @Composable
    override fun ScreenContent() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val source by viewModel.geoFilesSource.collectAsStateWithLifecycle()
        val busy by viewModel.isLoading.collectAsStateWithLifecycle()

        TvUserAssetScreen(
            uiState = uiState,
            source = source,
            busy = busy,
            onBack = ::finish,
            onSetSource = { viewModel.setGeoFilesSource(it, extDir) },
            onDownload = { viewModel.downloadGeoFilesAndRefresh(extDir) },
            onAdd = ::addAsset,
            onEdit = { openSourceEditor(assetId = it) },
            onDelete = { asset ->
                viewModel.removeAsset(asset.guid, asset.assetUrl.remarks, extDir).join()
                viewModel.uiState.value.assets.none { it.guid == asset.guid }
            }
        )
    }

    private fun addAsset(action: TvAddAssetAction) {
        when (action) {
            TvAddAssetAction.File -> files.launch()
            TvAddAssetAction.Url -> openSourceEditor()
            TvAddAssetAction.QRCode -> qrScanner.launch(Unit)
        }
    }

    private fun openSourceEditor(assetId: String? = null, scannedUrl: String? = null) {
        startActivity(Intent(this, TvUserAssetUrlActivity::class.java)
            .putExtra(TvUserAssetUrlActivity.EXTRA_ASSET_ID, assetId)
            .putExtra(TvUserAssetUrlActivity.EXTRA_SCANNED_URL, scannedUrl))
    }
}
