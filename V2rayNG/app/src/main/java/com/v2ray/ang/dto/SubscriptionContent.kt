package com.v2ray.ang.dto

import com.v2ray.ang.dto.entities.SubscriptionUsageInfo

data class SubscriptionContent(
    val text: String,
    val usageInfo: SubscriptionUsageInfo? = null,
)
