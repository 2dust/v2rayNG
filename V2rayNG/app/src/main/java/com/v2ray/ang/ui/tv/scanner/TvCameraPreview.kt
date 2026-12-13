package com.v2ray.ang.ui.tv.scanner

import android.util.Size
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.QRCodeDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun TvCameraPreview(onResult: (String) -> Unit, onCameraChanged: (Camera?) -> Unit, onFailure: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val result by rememberUpdatedState(onResult)
    val cameraChanged by rememberUpdatedState(onCameraChanged)
    val failure by rememberUpdatedState(onFailure)
    var surface by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(owner) {
        try {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val selector = when {
                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                // External cameras need not advertise either of the built-in lens facings.
                else -> CameraSelector.Builder().addCameraFilter { cameras -> cameras.take(1) }.build()
            }
            val found = AtomicBoolean(false)
            val main = ContextCompat.getMainExecutor(context)
            val preview = Preview.Builder().build().also { it.setSurfaceProvider { request -> surface = request } }
            val resolution = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            ).build()
            val analysis = ImageAnalysis.Builder().setResolutionSelector(resolution)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            val executor = Executors.newSingleThreadExecutor()
            try {
                val decoder = QRCodeDecoder.CameraFrameDecoder()
                analysis.setAnalyzer(executor) { frame ->
                    frame.use {
                        if (found.get()) return@use
                        val plane = it.planes[0]
                        val text = decoder.decode(plane.buffer, it.width, it.height, plane.rowStride)
                        if (!text.isNullOrEmpty() && found.compareAndSet(false, true)) {
                            main.execute {
                                if (isActive && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) result(text)
                                else found.set(false)
                            }
                        }
                    }
                }
                cameraChanged(provider.bindToLifecycle(owner, selector, preview, analysis))
                awaitCancellation()
            } finally {
                analysis.clearAnalyzer()
                provider.unbind(preview, analysis)
                executor.shutdown()
                cameraChanged(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(message = "TV QR scanner: could not start CameraX", throwable = e)
            failure()
        }
    }

    surface?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
}
