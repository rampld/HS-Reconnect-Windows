package com.rampld.hsreconnect

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class HsTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
        val currentlyActive = OverlayService.isRunning

        if (currentlyActive) {
            prefs.edit().putBoolean("enabled", false).apply()
            stopService(Intent(this, OverlayService::class.java))
            startService(Intent(this, ReconnectVpnService::class.java).setAction("STOP"))
            updateTileState(false)
        } else {
            if (!Settings.canDrawOverlays(this) || VpnService.prepare(this) != null) {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivityAndCollapse(intent)
                return
            }
            prefs.edit().putBoolean("enabled", true).apply()
            startService(Intent(this, ReconnectVpnService::class.java).setAction("START"))
            val ov = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(ov) else startService(ov)
            updateTileState(true)
        }
    }

    private fun updateTileState(forcedState: Boolean? = null) {
        val tile = qsTile ?: return
        val active = forcedState ?: OverlayService.isRunning
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "HS Reconnect"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (active) "ON" else "OFF"
        }
        tile.updateTile()
    }
}
