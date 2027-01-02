package com.v2ray.ang.ui.tv.main

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.tv.about.TvAboutActivity
import com.v2ray.ang.ui.tv.assets.TvUserAssetActivity
import com.v2ray.ang.ui.tv.backup.TvBackupActivity
import com.v2ray.ang.ui.tv.logcat.TvLogcatActivity
import com.v2ray.ang.ui.tv.perappproxy.TvPerAppProxyActivity
import com.v2ray.ang.ui.tv.server.TvOutboundEditorActivity
import com.v2ray.ang.ui.tv.settings.TvSettingsActivity
import com.v2ray.ang.ui.tv.subscription.TvSubSettingActivity
import com.v2ray.ang.ui.tv.updates.TvCheckUpdateActivity
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.ui.tv.routing.TvRoutingSettingActivity
import com.v2ray.ang.ui.tv.scanner.TvQrScanContract
import kotlin.math.roundToInt

/** Owns the TV presentation and destinations; import behavior is shared with the phone. */
class TvMainActivity : MainActivity() {
    private val qrScanner = registerForActivityResult(TvQrScanContract()) { text ->
        if (text != null) mainViewModel.onAction(MainAction.ImportBatchConfig(text))
    }

    private val outboundEditor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val restart = TvOutboundEditorActivity.shouldRestartService(data, mainViewModel.uiState.value.selectedGuid)
        mainViewModel.onAction(MainAction.RefreshGroups)
        if (restart) LauncherManager.restartService(this)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun MainContent(mainViewModel: MainViewModel, onAction: (MainAction) -> Unit, onNavigate: (MainDestination) -> Unit) {
        val platform = LocalBringIntoViewSpec.current
        val scrollSpec = remember(platform) { PixelAlignedBringIntoViewSpec(platform) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides scrollSpec) {
            TvMainScreen(mainViewModel, { action ->
                val type = when (action) {
                    MainAction.ImportQRcode -> return@TvMainScreen qrScanner.launch(Unit)
                    is MainAction.ImportManually -> EConfigType.fromInt(action.type)
                    is MainAction.EditServer -> action.profile.configType
                    else -> null
                }
                if (type != null && TvOutboundEditorActivity.supports(type)) {
                    val state = mainViewModel.uiState.value
                    val guid = (action as? MainAction.EditServer)?.guid
                    val selected = guid != null && guid == state.selectedGuid
                    outboundEditor.launch(TvOutboundEditorActivity.createIntent(this, type, guid, state.selectedGroupId, selected, state.isRunning))
                } else onAction(action)
            }) { destination ->
                val activityClass = when (destination) {
                    MainDestination.BackupRestore -> TvBackupActivity::class.java
                    MainDestination.Logcat -> TvLogcatActivity::class.java
                    MainDestination.PerAppProxy -> TvPerAppProxyActivity::class.java
                    MainDestination.Routing -> TvRoutingSettingActivity::class.java
                    MainDestination.About -> TvAboutActivity::class.java
                    MainDestination.Settings -> TvSettingsActivity::class.java
                    MainDestination.Subscriptions -> TvSubSettingActivity::class.java
                    MainDestination.UserAssets -> TvUserAssetActivity::class.java
                    MainDestination.CheckUpdate -> TvCheckUpdateActivity::class.java
                    else -> return@TvMainScreen onNavigate(destination)
                }
                settingsActivityLauncher.launch(Intent(this, activityClass))
            }
        }
    }

    companion object {
        internal fun isTelevisionUiMode(uiMode: Int): Boolean =
            (uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION

        fun registerLauncherRedirect(context: Context) {
            if (!isTelevisionUiMode(context.resources.configuration.uiMode)) return
            MainActivity.launchInterceptor = { activity ->
                if (activity is TvMainActivity) {
                    false
                } else {
                    activity.startActivity(Intent(activity, TvMainActivity::class.java).apply {
                        if (activity.intent?.getBooleanExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, false) == true) {
                            putExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, true)
                        }
                    })
                    activity.finish()
                    true
                }
            }
        }
    }
}

internal fun pixelAlignedScrollDistance(distance: Float): Float = distance.roundToInt().toFloat()

/**
 * Isolates [ExperimentalFoundationApi] while retaining the platform focus policy and rounding its
 * movement to lazy-list pixels, preventing one-pixel oscillation on Android TV. Reevaluate when
 * BringIntoViewSpec becomes stable; remove this adapter when the stable platform policy returns
 * pixel-aligned distances on the supported Compose and TV versions.
 */
@OptIn(ExperimentalFoundationApi::class)
private class PixelAlignedBringIntoViewSpec(
    private val delegate: BringIntoViewSpec
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float = pixelAlignedScrollDistance(
        delegate.calculateScrollDistance(offset = offset, size = size, containerSize = containerSize)
    )
}
