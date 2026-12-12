package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val LightColor = lightColorScheme(
    primary = Color(0xFF2563EB), // Arista Blue
    onPrimary = Color(0xFFF8FAFF), // Arista White
    primaryContainer = Color(0xFFDBEAFE), // Arista Blue Tint
    onPrimaryContainer = Color(0xFF102A56), // Deep Blue
    secondary = Color(0xFF0D9488), // Orange
    onSecondary = Color(0xFFFFFFFF), // White
    secondaryContainer = Color(0xFFCCFBF1), // Pale Orange
    onSecondaryContainer = Color(0xFF073B3A), // Dark Brown
    tertiary = Color(0xFF7C3AED), // Green
    onTertiary = Color(0xFFFFFFFF), // White
    tertiaryContainer = Color(0xFFEDE9FE), // Light Green
    onTertiaryContainer = Color(0xFF2E1065), // Dark Teal
    error = Color(0xFFBA1A1A), // Red
    errorContainer = Color(0xFFFFDAD6), // Light Red
    onError = Color(0xFFFFFFFF), // White
    onErrorContainer = Color(0xFF410002), // Dark Red
    background = Color(0xFFFFFFFF), // White
    onBackground = Color(0xFF17233D), // Near Black
    surface = Color(0xFFFFFFFF), // White
    onSurface = Color(0xFF0B1220), // Near Black
    surfaceVariant = Color(0xFFE8EEFA), // Light Purple Gray
    onSurfaceVariant = Color(0xFF46536B), // Dark Gray
    outline = Color(0xFF8292AE), // Medium Gray
    outlineVariant = Color(0xFFD5DEEF), // Light Gray
    inverseSurface = Color(0xFF17233D), // Dark Gray
    inverseOnSurface = Color(0xFFF3F7FF), // Very Light Gray
    inversePrimary = Color(0xFF93C5FD), // Silver Gray
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFF000000), // Black
    surfaceContainerLowest = Color(0xFFFFFFFF), // White
    surfaceContainerLow = Color(0xFFF7F7F7), // Very Light Gray
    surfaceContainer = Color(0xFFF1F1F1), // Light Gray
    surfaceContainerHigh = Color(0xFFEBEBEB), // Light Gray
    surfaceContainerHighest = Color(0xFFE5E5E5), // Light Gray
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF60A5FA), // Arista Blue
    onPrimary = Color(0xFF082F63), // Deep Blue
    primaryContainer = Color(0xFF1E3A8A), // Gray
    onPrimaryContainer = Color(0xFFDBEAFE), // Arista Blue Tint
    secondary = Color(0xFF2DD4BF), // Arista Turquoise
    onSecondary = Color(0xFF073B3A), // Deep Teal
    secondaryContainer = Color(0xFF134E4A), // Deep Teal Container
    onSecondaryContainer = Color(0xFFCCFBF1), // Pale Teal
    tertiary = Color(0xFFA78BFA), // Arista Violet
    onTertiary = Color(0xFF25104F), // Deep Violet
    tertiaryContainer = Color(0xFF4C1D95), // Violet Container
    onTertiaryContainer = Color(0xFFEDE9FE), // Light Violet
    error = Color(0xFFFFB4AB), // Light Red
    errorContainer = Color(0xFF93000A), // Dark Red
    onError = Color(0xFF690005), // Deep Red
    onErrorContainer = Color(0xFFFFDAD6), // Light Red
    background = Color(0xFF0B1220), // Arista Navy
    onBackground = Color(0xFFE7EEFC), // Light Gray
    surface = Color(0xFF111C2E), // Arista Surface
    onSurface = Color(0xFFE6E1E5), // Light Gray
    surfaceVariant = Color(0xFF29364F), // Dark Gray
    onSurfaceVariant = Color(0xFFB8C6DF), // Light Gray
    outline = Color(0xFF8292AE), // Grayish Purple
    outlineVariant = Color(0xFF49454F), // Dark Gray
    inverseSurface = Color(0xFFE6E1E5), // Light Gray
    inverseOnSurface = Color(0xFF1C1B1F), // Near Black
    inversePrimary = Color(0xFF000000), // Black
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFFC0C0C0), // Silver Gray
    surfaceContainerLowest = Color(0xFF080F1C), // Deep Navy
    surfaceContainerLow = Color(0xFF142238), // Navy
    surfaceContainer = Color(0xFF192A43), // Navy
    surfaceContainerHigh = Color(0xFF20344F), // Navy
    surfaceContainerHighest = Color(0xFF2B4260), // Navy
)

// Semantic Colors
val colorPing = Color(0xFF0D9488) // Teal
val colorPingRed = Color(0xFFDC4C64) // Rose
val colorConfigType = Color(0xFF7C3AED) // Violet
val colorFabActive = Color(0xFF2563EB) // Arista Blue
val colorFabInactiveLight = Color(0xFF8292AE) // Gray
val colorFabInactiveDark = Color(0xFF52627D) // Dark Gray
val dividerColorLight = Color(0xFFE0E0E0) // Light Gray
val dividerColorDark = Color(0xFF263650) // Dark Gray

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
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, true)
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
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColor
        else -> LightColor
    }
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
        MaterialTheme(
            colorScheme = colorScheme
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppNotificationBridge()
                content()
            }
        }
    }
}
