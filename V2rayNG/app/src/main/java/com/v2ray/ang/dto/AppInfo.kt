package com.v2ray.ang.dto

data class AppInfo(
    val appName: String,
    val packageName: String,
    val isSystemApp: Boolean,
    var isSelected: Int,
    val firstInstallTime: Long = 0L
)