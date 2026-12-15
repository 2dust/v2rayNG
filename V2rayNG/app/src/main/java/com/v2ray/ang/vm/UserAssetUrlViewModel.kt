package com.v2ray.ang.vm

import android.app.Application
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class UserAssetUrlViewModel(application: Application) : BaseViewModel(application) {

    sealed interface UserAssetUrlViewModelEvent : ViewModelEvent {
        object SaveSuccess : UserAssetUrlViewModelEvent
        object DeleteSuccess : UserAssetUrlViewModelEvent
    }

    fun saveAssetUrl(editAssetId: String, remarks: String, url: String) {
        if (remarks.isBlank() || url.isBlank()) return
        writeAsset(editAssetId) {
            val assets = MmkvManager.decodeAssetUrls()
            if (assets.any { it.assetUrl.remarks == remarks && it.guid != editAssetId }) {
                toast(R.string.msg_remark_is_duplicate)
                return@writeAsset null
            }

            val previous = assets.firstOrNull { it.guid == editAssetId }?.assetUrl
            val updated = previous?.copy(remarks = remarks, url = url) ?: AssetUrlItem(remarks, url)
            check(MmkvManager.encodeAsset(editAssetId, updated)) { "Asset storage rejected the write" }
            if (previous != null && previous != updated) removeOldDownload(editAssetId, previous.remarks)
            UserAssetUrlViewModelEvent.SaveSuccess
        }
    }

    fun deleteAssetUrl(editAssetId: String) {
        if (editAssetId.isEmpty()) return
        writeAsset(editAssetId) {
            MmkvManager.removeAssetUrl(editAssetId)
            UserAssetUrlViewModelEvent.DeleteSuccess
        }
    }

    private fun writeAsset(assetId: String, write: () -> UserAssetUrlViewModelEvent?) {
        if (isLoading.value) return
        launchLoading {
            val event = try {
                withContext(Dispatchers.IO) { write() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to write asset (asset=$assetId)", e)
                toastError(R.string.toast_failure)
                return@launchLoading
            }
            if (event == null) return@launchLoading
            if (event == UserAssetUrlViewModelEvent.SaveSuccess) toastSuccess(R.string.toast_success)
            _viewModelEvent.send(event)
        }
    }

    private fun removeOldDownload(assetId: String, name: String) {
        if (!isLocalAssetFileName(name)) return
        val directory = Utils.userAssetPath(app)
        if (directory.isEmpty()) return
        val file = File(directory, name)
        try {
            if (file.isFile && !file.delete()) LogUtil.w(AppConfig.TAG, "Failed to delete old asset (asset=$assetId)")
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to delete old asset (asset=$assetId)", e)
        }
    }
}
