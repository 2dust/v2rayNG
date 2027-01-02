package com.v2ray.ang.ui.mobile.base

import android.os.Bundle
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.helper.PermissionHelper
import com.v2ray.ang.helper.QRCodeScannerHelper

/**
 * Base activity for screens that request permissions or scan QR codes.
 */
abstract class HelperBaseComponentActivity : BaseComponentActivity() {

    private lateinit var permissionRequester: PermissionHelper
    private lateinit var qrCodeScanner: QRCodeScannerHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        permissionRequester = PermissionHelper(this)
        qrCodeScanner = QRCodeScannerHelper(this)
    }

    /**
     * Check if permission is granted and request it if not.
     * Convenience method that delegates to permissionRequester.
     *
     * @param permissionType The type of permission to check and request
     * @param onGranted Callback to execute when permission is granted
     */
    protected fun checkAndRequestPermission(
        permissionType: PermissionType,
        onGranted: () -> Unit
    ) {
        permissionRequester.request(permissionType, onGranted)
    }

    /**
     * Launch QR code scanner with camera permission check.
     * Convenience method that delegates to qrCodeScanner helper.
     *
     * @param onResult Callback invoked with the scan result string (null if cancelled or failed)
     */
    protected fun launchQRCodeScanner(
        onResult: (String?) -> Unit
    ) {
        qrCodeScanner.launch(onResult)
    }
}