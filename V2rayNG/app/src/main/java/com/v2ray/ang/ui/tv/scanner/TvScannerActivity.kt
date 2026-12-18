package com.v2ray.ang.ui.tv.scanner

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.vm.ScannerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ScanResultExtra = "SCAN_RESULT"
private const val ScanningStateKey = "tv_scanner_active"

/** Keeps all TV callers on the TV scanner without changing the phone or shortcut contract. */
internal class TvQrScanContract : ActivityResultContract<Unit, String?>() {
    override fun createIntent(context: Context, input: Unit): Intent = Intent(context, TvScannerActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): String? =
        if (resultCode == Activity.RESULT_OK) intent?.getStringExtra(ScanResultExtra) else null
}

class TvScannerActivity : BaseComponentActivity() {
    private val viewModel: ScannerViewModel by viewModels()
    private var scanning by mutableStateOf(false)
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanning = true else toast(R.string.toast_permission_denied)
    }
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.decodeQrCodeFromUri(uri, contentResolver)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        scanning = savedInstanceState?.getBoolean(ScanningStateKey) == true && hasCameraPermission()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    if (event is ScannerViewModel.ScannerViewModelEvent.ScanResult) finishWithResult(event.text)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ScanningStateKey, scanning)
    }

    @Composable
    override fun ScreenContent() {
        // Don't restore focus to the image fallback while camera detection is still pending.
        val detectedCamera by produceState<Boolean?>(null) { value = withContext(Dispatchers.IO) { hasConnectedCamera() } }
        val hasCamera = detectedCamera ?: return
        TvScannerScreen(
            hasCamera = hasCamera,
            scanning = hasCamera && scanning,
            onBack = ::finish,
            onStart = ::startCameraScan,
            onStop = { scanning = false },
            onPickImage = ::selectImage,
            onResult = { if (scanning) finishWithResult(it) },
            onCameraFailed = {
                scanning = false
                toast(R.string.toast_failure)
            }
        )
    }

    private fun hasConnectedCamera(): Boolean {
        return try {
            getSystemService(CameraManager::class.java)?.cameraIdList.orEmpty().isNotEmpty()
        } catch (e: CameraAccessException) {
            LogUtil.e(message = "TV QR scanner: failed to enumerate cameras", throwable = e)
            false
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCameraScan() {
        if (hasCameraPermission()) {
            scanning = true
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun selectImage() {
        scanning = false
        try {
            pickImage.launch("image/*")
        } catch (e: ActivityNotFoundException) {
            LogUtil.e(message = "TV QR scanner: no image picker", throwable = e)
            toast(R.string.toast_require_file_manager)
        }
    }

    private fun finishWithResult(text: String) {
        if (isFinishing) return
        setResult(RESULT_OK, Intent().putExtra(ScanResultExtra, text))
        finish()
    }
}
