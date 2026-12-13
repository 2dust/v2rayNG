package com.arista.vpn.ui.tv.assets

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arista.vpn.R
import com.arista.vpn.extension.toast
import com.arista.vpn.ui.mobile.base.HelperBaseComponentActivity
import com.arista.vpn.util.Utils
import com.arista.vpn.vm.UserAssetViewModel
import java.io.File

class TvUserAssetActivity : HelperBaseComponentActivity() {
    private val viewModel: UserAssetViewModel by viewModels()
    private val extDir by lazy { File(Utils.userAssetPath(this)) }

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
            TvAddAssetAction.File -> launchFileChooser { uri -> uri?.let { viewModel.importLocalAsset(it, extDir) } }
            TvAddAssetAction.Url -> openSourceEditor()
            TvAddAssetAction.QRCode -> launchQRCodeScanner { url ->
                if (url == null) return@launchQRCodeScanner
                if (Utils.isValidUrl(url)) {
                    openSourceEditor(scannedUrl = url)
                } else {
                    toast(R.string.toast_invalid_url)
                }
            }
        }
    }

    private fun openSourceEditor(assetId: String? = null, scannedUrl: String? = null) {
        startActivity(Intent(this, TvUserAssetUrlActivity::class.java)
            .putExtra(TvUserAssetUrlActivity.EXTRA_ASSET_ID, assetId)
            .putExtra(TvUserAssetUrlActivity.EXTRA_SCANNED_URL, scannedUrl))
    }
}
