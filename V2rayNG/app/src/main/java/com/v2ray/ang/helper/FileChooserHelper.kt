package com.v2ray.ang.helper

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.util.LogUtil

/**
 * Helper for choosing and creating files using Android Storage Access Framework.
 * Register handlers on every activity creation so a pending result survives recreation.
 */
class FileChooserHelper(
    private val activity: ComponentActivity,
    onFileSelected: (Uri) -> Unit,
    onDocumentCreated: ((Uri) -> Unit)? = null
) {
    private val fileChooserLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let(onFileSelected)
    }

    private val documentCreateLauncher = onDocumentCreated?.let { onCreated ->
        activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            uri?.let(onCreated)
        }
    }

    fun launch() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }

        try {
            fileChooserLauncher.launch(
                Intent.createChooser(intent, activity.getString(R.string.title_file_chooser))
            )
        } catch (ex: ActivityNotFoundException) {
            LogUtil.e(AppConfig.TAG, "File chooser activity not found", ex)
            activity.toast(R.string.toast_require_file_manager)
        }
    }

    fun createDocument(fileName: String) {
        try {
            checkNotNull(documentCreateLauncher) { "Missing onDocumentCreated handler" }.launch(fileName)
        } catch (ex: ActivityNotFoundException) {
            LogUtil.e(AppConfig.TAG, "Document creator activity not found", ex)
            activity.toast(R.string.toast_require_file_manager)
        }
    }
}
