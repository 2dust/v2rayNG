package com.v2ray.ang.vm

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.AssetUrlItem
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UserAssetUrlViewModel(application: Application) : BaseViewModel(application) {

    sealed interface UserAssetUrlViewModelEvent : ViewModelEvent {
        object SaveSuccess : UserAssetUrlViewModelEvent
        object DeleteSuccess : UserAssetUrlViewModelEvent
    }

    fun saveAssetUrl(editAssetId: String, remarks: String, url: String, extDir: File) {
        if (isLoading.value || remarks.isEmpty() || url.isEmpty()) return
        launchLoading {
            val saved = withContext(Dispatchers.IO) { saveAsset(editAssetId, remarks, url, extDir) }
            if (saved) {
                toastSuccess(R.string.toast_success)
                _viewModelEvent.send(UserAssetUrlViewModelEvent.SaveSuccess)
            }
        }
    }

    private fun saveAsset(editAssetId: String, remarks: String, url: String, extDir: File): Boolean {
        val assetList = MmkvManager.decodeAssetUrls()
        if (assetList.any { it.assetUrl.remarks == remarks && it.guid != editAssetId }) {
            toast(R.string.msg_remark_is_duplicate)
            return false
        }

        val previous = assetList.firstOrNull { it.guid == editAssetId }
        val updated = previous?.assetUrl?.copy(remarks = remarks, url = url) ?: AssetUrlItem(remarks, url)
        val saved = try {
            MmkvManager.encodeAsset(previous?.guid.orEmpty(), updated)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to save asset (asset=$editAssetId)", e)
            false
        }
        if (!saved) {
            toastError(R.string.toast_failure)
            return false
        }
        val old = previous?.assetUrl
        if (old != null && old != updated && isLocalAssetFileName(old.remarks)) {
            val file = extDir.resolve(old.remarks)
            try {
                if (file.isFile && !file.delete()) LogUtil.w(AppConfig.TAG, "Failed to delete old asset (asset=$editAssetId)")
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to delete old asset (asset=$editAssetId)", e)
            }
        }
        return true
    }

    fun deleteAssetUrl(editAssetId: String) {
        if (editAssetId.isNotEmpty()) {
            MmkvManager.removeAssetUrl(editAssetId)
            viewModelScope.launch {
                _viewModelEvent.send(UserAssetUrlViewModelEvent.DeleteSuccess)
            }
        }
    }
}
