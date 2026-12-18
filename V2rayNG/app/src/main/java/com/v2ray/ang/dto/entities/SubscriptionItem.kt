package com.v2ray.ang.dto.entities

data class SubscriptionItem(
    var remarks: String = "",
    var url: String = "",
    var enabled: Boolean = true,
    val addedTime: Long = System.currentTimeMillis(),
    var lastUpdated: Long = -1,
    var autoUpdate: Boolean = false,
    var updateInterval: Long = 1440, // in minutes, default to 24 hours
    var prevProfile: String? = null,
    var nextProfile: String? = null,
    var filter: String? = null,
    var allowInsecureUrl: Boolean = false,
    var userAgent: String? = null,
    var requestHeaders: String? = null,
    var usageInfo: SubscriptionUsageInfo? = null,
    /** Text of the "Config links" box; read it through [configLinkList]. */
    var configLinks: String? = null,
) {
    fun configLinkList(): List<String> =
        configLinks.orEmpty().lines().map(String::trim).filter(String::isNotEmpty).distinct()

    fun hasConfigLinks(): Boolean = configLinkList().isNotEmpty()

    fun hasUpdateSource(): Boolean = url.isNotEmpty() || hasConfigLinks()
}

