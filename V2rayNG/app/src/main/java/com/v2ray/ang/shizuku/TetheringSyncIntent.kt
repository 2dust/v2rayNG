package com.v2ray.ang.shizuku

import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager

/** Only a confirmed Start can be recovered by a replacement UserService. */
internal class TetheringSyncIntent private constructor(val token: String, private val phase: Phase) {
    private enum class Phase { STARTING, ENABLED, STOPPING }

    val isPending: Boolean get() = phase != Phase.ENABLED
    val isStopping: Boolean get() = phase == Phase.STOPPING

    fun stopping(): String = stopping(token)

    fun afterHotspotRollback(rolledBackToken: String, stopped: Boolean): String? =
        if (token != rolledBackToken) null else if (stopped) "" else stopping()

    companion object {
        // Serializes same-process IPC transactions with reconciliation of their saved intent.
        val operationLock = Any()
        private const val STARTING_PREFIX = "starting:"
        private const val STOPPING_PREFIX = "stopping:"

        fun starting(token: String): String = STARTING_PREFIX + token
        fun stopping(token: String): String = STOPPING_PREFIX + token

        fun fromStored(value: String?): TetheringSyncIntent? {
            val stored = value.orEmpty()
            val (token, phase) = when {
                stored.startsWith(STARTING_PREFIX) -> stored.removePrefix(STARTING_PREFIX) to Phase.STARTING
                stored.startsWith(STOPPING_PREFIX) -> stored.removePrefix(STOPPING_PREFIX) to Phase.STOPPING
                // Released builds saved a bare token for an enabled session.
                else -> stored to Phase.ENABLED
            }
            return token.takeIf { it.isNotBlank() }?.let { TetheringSyncIntent(it, phase) }
        }
    }
}

internal fun persistHotspotRollback(token: String, stopped: Boolean) = synchronized(TetheringSyncIntent.operationLock) {
    val key = AppConfig.PREF_SHIZUKU_SYNC_TOKEN
    val intent = TetheringSyncIntent.fromStored(MmkvManager.decodeSettingsString(key))
    val saved = intent?.afterHotspotRollback(token, stopped) ?: return@synchronized
    check(MmkvManager.encodeSettings(key, saved)) { "Unable to persist the hotspot rollback" }
}

/** Resolve a pending command or retain a paused TUN. Neither path starts an engine. */
internal fun reconcileSavedTetheringIntent(
    service: IShizukuTetheringService,
    lease: ICoreTetheringLease?,
    expectedToken: String? = null,
    retainPaused: Boolean = false,
    beforeReconcile: () -> Unit = {},
): TetheringSyncIntent? = synchronized(TetheringSyncIntent.operationLock) {
    val key = AppConfig.PREF_SHIZUKU_SYNC_TOKEN
    val intent = TetheringSyncIntent.fromStored(MmkvManager.decodeSettingsString(key)) ?: return@synchronized null
    if (expectedToken != null && intent.token != expectedToken) return@synchronized null
    if (!intent.isPending && !retainPaused) return@synchronized intent

    beforeReconcile()
    val result = service.reconcileRouting(intent.token, intent.isStopping, !intent.isPending, lease)
    if (!intent.isPending) return@synchronized intent
    val saved = when (result) {
        ShizukuTetheringService.RECONCILE_ENABLED -> intent.token
        ShizukuTetheringService.RECONCILE_CLEARED -> ""
        else -> return@synchronized intent
    }
    check(MmkvManager.encodeSettings(key, saved)) { "Unable to persist the reconciled tethering intent" }
    TetheringSyncIntent.fromStored(saved)
}
