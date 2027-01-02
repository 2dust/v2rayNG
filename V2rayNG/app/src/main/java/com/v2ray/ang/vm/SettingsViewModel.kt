package com.v2ray.ang.vm

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.LauncherIcon
import com.v2ray.ang.handler.AppIconManager
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

class SettingsViewModel(application: Application) : BaseViewModel(application) {

    private val _launcherIcon = MutableStateFlow<LauncherIcon?>(null)
    val launcherIcon: StateFlow<LauncherIcon?> = _launcherIcon
        .onStart { loadLauncherIcon() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), null)

    private var iconChangeJob: Job? = null

    private val _systemVpnSettingsAvailable = MutableStateFlow(false)
    val systemVpnSettingsAvailable = _systemVpnSettingsAvailable.asStateFlow()

    suspend fun refreshSystemVpnSettingsAvailability() {
        _systemVpnSettingsAvailable.value = withContext(Dispatchers.IO) {
            // Android exposes the VPN page, not a direct link to the Always-on VPN switch.
            Intent(Settings.ACTION_VPN_SETTINGS).resolveActivity(getApplication<Application>().packageManager) != null
        }
    }

    fun openSystemVpnSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (error: ActivityNotFoundException) {
            reportSystemVpnSettingsFailure(error)
        } catch (error: SecurityException) {
            reportSystemVpnSettingsFailure(error)
        }
    }

    fun openModeHelp(context: Context) {
        Utils.openUri(context, AppConfig.APP_WIKI_MODE)
    }

    private fun reportSystemVpnSettingsFailure(error: RuntimeException) {
        LogUtil.e(AppConfig.TAG, "Cannot open system VPN settings", error)
        toastError(R.string.toast_system_vpn_settings_unavailable)
    }

    /**
     * Checks for root access and requests it if necessary.
     * Updates [isLoading] during the process.
     */
    fun checkAndRequestRoot(onSuccess: () -> Unit) {
        launchLoading {
            val hasRoot = withContext(Dispatchers.IO) {
                RootManager.refresh()
            }
            if (hasRoot) {
                onSuccess()
            } else {
                toastError(R.string.toast_root_required)
            }
        }
    }

    /**
     * Validates if the given string is a valid observatory duration.
     * Shows error toast if invalid.
     * @return The trimmed value if valid, null otherwise.
     */
    fun validateObservatoryDuration(value: String): String? {
        val duration = value.trim()
        return if (AppConfig.OBSERVATORY_DURATION_PATTERN.matches(duration)) {
            duration
        } else {
            toastError(R.string.toast_invalid_observatory_duration)
            null
        }
    }

    /**
     * Validates if the given string is a valid observatory sampling value.
     * Shows error toast if invalid.
     * @return The value if valid, null otherwise.
     */
    fun validateObservatorySampling(value: String): String? {
        val sampling = value.trim().toIntOrNull()?.takeIf { it > 0 }
        return if (sampling != null) {
            sampling.toString()
        } else {
            toastError(R.string.toast_invalid_observatory_sampling)
            null
        }
    }

    fun selectLauncherIcon(icon: LauncherIcon) {
        val previous = _launcherIcon.value ?: return
        if (previous == icon || iconChangeJob?.isActive == true) return
        iconChangeJob = viewModelScope.launch {
            try {
                AppIconManager.setIcon(getApplication(), previous, icon)
                _launcherIcon.value = icon
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(
                    AppConfig.TAG,
                    "Failed to switch launcher icon from $previous to $icon",
                    e
                )
                toastError(R.string.toast_app_icon_failed)
            }
        }
    }

    private suspend fun loadLauncherIcon() {
        if (_launcherIcon.value != null) return
        try {
            _launcherIcon.value = AppIconManager.getCurrentIcon(getApplication())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to load launcher icon", e)
        }
    }
}
