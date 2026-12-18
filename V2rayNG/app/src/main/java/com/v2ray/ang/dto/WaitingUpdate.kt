package com.v2ray.ang.dto

/** What a group with config links still has to apply once the core is stopped. */
data class WaitingUpdate(
    /** Downloaded contents by link, not in the group yet. They hold proxy configs, so never log them. */
    val contents: Map<String, SubscriptionContent> = emptyMap(),
    /** The group got new configs, but the test and clean-up that follow have not finished. */
    val needsTest: Boolean = false,
)
