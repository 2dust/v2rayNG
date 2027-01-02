package com.v2ray.ang.handler

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import android.content.pm.PackageManager.DONT_KILL_APP
import android.os.Build
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.enums.LauncherIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android owns the enabled launcher aliases, including across app updates. */
object AppIconManager {
    // Relative manifest aliases use the namespace even when F-Droid adds an application ID suffix.
    private val namespace = BuildConfig::class.java.name.substringBeforeLast('.')

    private fun LauncherIcon.component(context: Context) = ComponentName(context, "$namespace.$alias")

    suspend fun getCurrentIcon(context: Context): LauncherIcon = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        LauncherIcon.entries.first { icon ->
            when (pm.getComponentEnabledSetting(icon.component(context))) {
                COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.DEFAULT
                COMPONENT_ENABLED_STATE_ENABLED -> true
                else -> false
            }
        }
    }

    suspend fun setIcon(context: Context, previous: LauncherIcon, icon: LauncherIcon) = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val enable = icon.component(context)
        val disable = previous.component(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.setComponentEnabledSettings(
                listOf(
                    PackageManager.ComponentEnabledSetting(enable, COMPONENT_ENABLED_STATE_ENABLED, DONT_KILL_APP),
                    PackageManager.ComponentEnabledSetting(disable, COMPONENT_ENABLED_STATE_DISABLED, DONT_KILL_APP)
                )
            )
        } else {
            setIconLegacy(pm, enable, disable)
        }
    }

    // Until minSdk reaches 33, enable first so a failed switch cannot leave the app without a launcher.
    internal fun setIconLegacy(pm: PackageManager, enable: ComponentName, disable: ComponentName) {
        val originalState = pm.getComponentEnabledSetting(enable)
        pm.setComponentEnabledSetting(enable, COMPONENT_ENABLED_STATE_ENABLED, DONT_KILL_APP)
        try {
            pm.setComponentEnabledSetting(disable, COMPONENT_ENABLED_STATE_DISABLED, DONT_KILL_APP)
        } catch (e: RuntimeException) {
            pm.setComponentEnabledSetting(enable, originalState, DONT_KILL_APP)
            throw e
        }
    }
}
