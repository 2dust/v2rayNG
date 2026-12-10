package com.v2ray.ang.ui.tv.scanner

import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.TorchState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.dpadTopBarFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import com.v2ray.ang.util.LogUtil
import java.util.concurrent.ExecutionException

private enum class ScannerControl { Back, Scan, Torch, Image }

@Composable
internal fun TvScannerScreen(
    hasCamera: Boolean, scanning: Boolean, onBack: () -> Unit, onStart: () -> Unit,
    onStop: () -> Unit, onPickImage: () -> Unit, onResult: (String) -> Unit, onCameraFailed: () -> Unit
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var camera by remember { mutableStateOf<Camera?>(null) }
    val activeCamera = camera.takeIf { scanning }
    val torch = activeCamera?.takeIf { it.cameraInfo.hasFlashUnit() }
    var torchOn by remember(torch) { mutableStateOf(false) }
    DisposableEffect(torch, lifecycle) {
        val state = torch?.cameraInfo?.torchState
        val observer = Observer<Int> { torchOn = it == TorchState.ON }
        state?.observe(lifecycle, observer)
        onDispose { state?.removeObserver(observer) }
    }

    val targets = remember { ScannerControl.entries.associateWith { FocusRequester() } }
    val controls = remember(hasCamera, torch != null) {
        buildList {
            add(ScannerControl.Back)
            if (hasCamera) add(ScannerControl.Scan)
            if (torch != null) add(ScannerControl.Torch)
            add(ScannerControl.Image)
        }
    }
    val order = remember(controls) { controls.map(targets::getValue) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var lastControl by rememberSaveable { mutableStateOf(ScannerControl.Back) }
    LaunchedEffect(windowFocused, controls) {
        if (windowFocused) {
            val target = lastControl.takeIf { it in controls } ?: when (lastControl) {
                ScannerControl.Torch -> if (hasCamera) ScannerControl.Scan else ScannerControl.Image
                ScannerControl.Scan -> ScannerControl.Image
                else -> ScannerControl.Back
            }
            requestFocusWhenReady(targets.getValue(target))
        }
    }

    @Composable
    fun action(control: ScannerControl, icon: Int, label: Int, description: Int, onClick: () -> Unit) {
        val target = targets.getValue(control)
        TvIconButton(
            painterResource(icon), stringResource(label), onClick,
            Modifier.onFocusChanged { if (it.isFocused && windowFocused) lastControl = control }
                .dpadTopBarFocusNavigation(target, order) { true },
            target, contentDescription = stringResource(description)
        )
    }

    Scaffold(topBar = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            action(ScannerControl.Back, R.drawable.ic_tv_arrow_back_24dp, R.string.action_back, R.string.acc_back, onBack)
            Text(stringResource(R.string.menu_item_import_config_qrcode), Modifier.weight(1f).padding(start = 8.dp),
                style = MaterialTheme.typography.titleLarge)
            if (hasCamera) {
                action(ScannerControl.Scan,
                    if (scanning) R.drawable.ic_stop_24dp else R.drawable.ic_scan_24dp,
                    if (scanning) R.string.action_stop_scan else R.string.action_start_scan,
                    if (scanning) R.string.acc_stop_scanner else R.string.acc_start_scanner,
                    if (scanning) onStop else onStart)
            }
            if (torch != null) {
                action(ScannerControl.Torch,
                    if (torchOn) R.drawable.ic_flash_on_24dp else R.drawable.ic_flash_off_24dp,
                    R.string.action_torch, if (torchOn) R.string.acc_turn_torch_off else R.string.acc_turn_torch_on) {
                    val request = torch.cameraControl.enableTorch(!torchOn)
                    request.addListener({
                        try {
                            if (!request.isCancelled) request.get()
                        } catch (e: ExecutionException) {
                            // CameraX cancels pending torch requests when the scanner is stopped.
                            if (e.cause is CameraControl.OperationCanceledException) return@addListener
                            LogUtil.e(message = "TV QR scanner: could not change flashlight state", throwable = e)
                            if (lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) context.toast(R.string.toast_failure)
                        }
                    }, ContextCompat.getMainExecutor(context))
                }
            }
            action(ScannerControl.Image, R.drawable.ic_image_24dp, R.string.action_select_image, R.string.acc_select_image, onPickImage)
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            if (scanning) {
                TvCameraPreview(onResult, { camera = it }, onCameraFailed)
                if (activeCamera != null) {
                    Box(Modifier.size(240.dp).border(2.dp, Color.White, RoundedCornerShape(12.dp)))
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(if (hasCamera) R.drawable.ic_scan_24dp else R.drawable.ic_image_24dp),
                        contentDescription = null, modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(if (hasCamera) R.string.menu_item_scan_qrcode else R.string.action_select_image),
                        style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}
