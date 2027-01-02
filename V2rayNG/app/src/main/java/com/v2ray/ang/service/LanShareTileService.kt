package com.v2ray.ang.service

import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.root.RootManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick settings tile for [AppConfig.PREF_ROOT_LAN_SHARING]. Flipping it restarts a running
 * service so the tether rules are added or removed right away instead of on the next connect.
 */
class LanShareTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun attachBaseContext(newBase: Context?) {
        super.attachBaseContext(newBase?.let(AppLocaleManager::localizedContext))
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val enable = !MmkvManager.decodeSettingsBool(AppConfig.PREF_ROOT_LAN_SHARING)
        if (!enable || RootManager.cachedRoot()) {
            apply(enable)
            return
        }
        // Probing spawns su and blocks, so never on the main thread.
        scope.launch {
            if (RootManager.refresh()) apply(true)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun apply(enable: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_ROOT_LAN_SHARING, enable)
        updateTile()
        // No-op when the service is stopped; the pref is read on the next start.
        LauncherManager.restartService(this)
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_lan_share_tile)
        tile.label = getString(R.string.app_tile_lan_share_name)
        tile.state = if (MmkvManager.decodeSettingsBool(AppConfig.PREF_ROOT_LAN_SHARING)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
