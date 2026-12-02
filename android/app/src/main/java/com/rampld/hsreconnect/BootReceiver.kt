package com.rampld.hsreconnect

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("hs_ov", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", false)) return

        if (Settings.canDrawOverlays(context) && VpnService.prepare(context) == null) {
            context.startService(Intent(context, ReconnectVpnService::class.java).setAction("START"))
            val ov = Intent(context, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(ov) else context.startService(ov)
        }
    }
}
