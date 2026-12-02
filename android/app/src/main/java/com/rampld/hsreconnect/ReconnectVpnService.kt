package com.rampld.hsreconnect

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor

class ReconnectVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "START" -> enableVpn(dropMode = false)
            "RESET" -> {
                // Включаем чёрную дыру на 650мс для пакетов Hearthstone — разрывает TCP-сессию матча
                enableVpn(dropMode = true)
                Thread {
                    Thread.sleep(650)
                    disableVpn()
                }.start()
            }
            "STOP" -> {
                disableVpn()
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun enableVpn(dropMode: Boolean) {
        disableVpn()
        if (!dropMode) return
        try {
            val builder = Builder()
                .setSession("HS Reconnect")
                .addAddress("10.0.0.2", 32)
                .addRoute("0.0.0.0", 0)
            try {
                builder.addAllowedApplication("com.blizzard.wtcg.hearthstone")
            } catch (_: Exception) {}
            vpnInterface = builder.establish()
        } catch (_: Exception) {}
    }

    private fun disableVpn() {
        try { vpnInterface?.close() } catch (_: Exception) {}
        vpnInterface = null
    }

    override fun onDestroy() {
        disableVpn()
        super.onDestroy()
    }
}
