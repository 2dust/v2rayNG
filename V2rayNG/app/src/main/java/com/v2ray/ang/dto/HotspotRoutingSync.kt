package com.v2ray.ang.dto

import java.io.Serializable

/** Authenticated native-core lifecycle update for the shell-owned tethering daemon. */
data class HotspotRoutingSync(
    val token: String,
    val event: Int,
    val snapshot: HotspotRoutingSnapshot? = null,
    val detail: String = "",
    val previousLaunchId: String? = null,
    val applyRequestId: String? = null,
) : Serializable {
    companion object {
        private const val serialVersionUID = 1L

        const val EVENT_CORE_STOPPING = 1
        const val EVENT_CORE_STARTED = 2
        const val EVENT_CORE_START_FAILED = 3
        const val EVENT_RECONCILE = 4
        const val EVENT_HOTSPOT_ROLLED_BACK = 5
        const val EVENT_HOTSPOT_ROLLBACK_PENDING = 6
    }
}
