package com.v2ray.ang.enums

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.v2ray.ang.R

enum class LauncherIcon(
    val alias: String,
    @DrawableRes val iconRes: Int,
    @StringRes val labelRes: Int
) {
    DEFAULT("DefaultLauncher", R.mipmap.ic_launcher, R.string.app_icon_default),
    DARK("DarkLauncher", R.mipmap.ic_launcher_dark, R.string.app_icon_dark)
}
