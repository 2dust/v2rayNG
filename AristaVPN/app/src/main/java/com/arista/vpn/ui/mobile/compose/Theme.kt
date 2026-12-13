package com.arista.vpn.ui.mobile.compose

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.arista.vpn.AppConfig
import com.arista.vpn.handler.AppNotificationManager
import com.arista.vpn.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val LightColor = lightColorScheme(
    primary = Color(0xFF2878B8),
    onPrimary = Color(0xFFEAF6FF),
    primaryContainer = Color(0xFFCBE8FA),
    onPrimaryContainer = Color(0xFF17466C),
    secondary = Color(0xFF48A96A),
    onSecondary = Color(0xFF173F2A),
    secondaryContainer = Color(0xFFDDF3C6),
    onSecondaryContainer = Color(0xFF315A28),
    tertiary = Color(0xFFB4D94B),
    onTertiary = Color(0xFF3C5015),
    tertiaryContainer = Color(0xFFEAF5B8),
    onTertiaryContainer = Color(0xFF4B5E1B),
    error = Color(0xFFB84D59),
    errorContainer = Color(0xFFF8DDE0),
    onError = Color(0xFFFCECEF),
    onErrorContainer = Color(0xFF71313A),
    background = Color(0xFFEAF6FF),
    onBackground = Color(0xFF24445F),
    surface = Color(0xFFE4F2FC),
    onSurface = Color(0xFF24445F),
    surfaceVariant = Color(0xFFD5EAF8),
    onSurfaceVariant = Color(0xFF496982),
    outline = Color(0xFF8EADC3),
    outlineVariant = Color(0xFFBDD6E8),
    inverseSurface = Color(0xFF345A78),
    inverseOnSurface = Color(0xFFEAF6FF),
    inversePrimary = Color(0xFFB8DDF4),
    scrim = Color(0x992B5270),
    surfaceTint = Color(0xFF2878B8),
    surfaceContainerLowest = Color(0xFFEAF6FF),
    surfaceContainerLow = Color(0xFFDDEFFC),
    surfaceContainer = Color(0xFFD4E9F8),
    surfaceContainerHigh = Color(0xFFCBE3F4),
    surfaceContainerHighest = Color(0xFFC1DDEF)
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF35B9F5),
    onPrimary = Color(0xFF001B2B),
    primaryContainer = Color(0xFF123C70),
    onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = Color(0xFF18D5C4),
    onSecondary = Color(0xFF00201D),
    secondaryContainer = Color(0xFF075B61),
    onSecondaryContainer = Color(0xFFB7FFF6),
    tertiary = Color(0xFF9B63FF),
    onTertiary = Color(0xFF210047),
    tertiaryContainer = Color(0xFF48218A),
    onTertiaryContainer = Color(0xFFE9D9FF),
    error = Color(0xFFFF8795),
    errorContainer = Color(0xFF7A2434),
    onError = Color(0xFF39000A),
    onErrorContainer = Color(0xFFFFD9DE),
    background = Color(0xFF050D1B),
    onBackground = Color(0xFFEAF2FF),
    surface = Color(0xFF0A172B),
    onSurface = Color(0xFFEAF2FF),
    surfaceVariant = Color(0xFF142744),
    onSurfaceVariant = Color(0xFFA9BBD6),
    outline = Color(0xFF496486),
    outlineVariant = Color(0xFF263D5C),
    inverseSurface = Color(0xFFEAF2FF),
    inverseOnSurface = Color(0xFF0A172B),
    inversePrimary = Color(0xFF176B9C),
    scrim = Color(0xCC000611),
    surfaceTint = Color(0xFF35B9F5),
    surfaceContainerLowest = Color(0xFF030916),
    surfaceContainerLow = Color(0xFF0A172B),
    surfaceContainer = Color(0xFF0E1D35),
    surfaceContainerHigh = Color(0xFF142744),
    surfaceContainerHighest = Color(0xFF1B3152)
)

val colorPing = Color(0xFF48A96A)
val colorPingRed = Color(0xFFB84D59)
val colorConfigType = Color(0xFF6E8FC0)
val colorFabActive = Color(0xFF2878B8)
val colorFabInactiveLight = Color(0xFF8EADC3)
val colorFabInactiveDark = Color(0xFF66869D)
val dividerColorLight = Color(0xFFBDD6E8)
val dividerColorDark = Color(0xFF597B94)

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppNotification provides AppNotificationManager
    ) {
        MaterialTheme(colorScheme = if (darkTheme) DarkColor else LightColor) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppNotificationBridge()
                content()
            }
        }
    }
}
