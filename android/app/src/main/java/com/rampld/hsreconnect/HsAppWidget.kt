package com.rampld.hsreconnect

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.widget.RemoteViews

class HsAppWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE = "com.rampld.hsreconnect.WIDGET_TOGGLE"

        fun updateAllWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, HsAppWidget::class.java))
            if (ids.isEmpty()) return

            val active = OverlayService.isRunning
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_hs)
                views.setTextViewText(R.id.widget_status, if (active) "● ON" else "○ OFF")
                views.setTextColor(R.id.widget_status, Color.parseColor(if (active) "#4CAF50" else "#9E9E9E"))
                views.setInt(R.id.widget_root, "setBackgroundColor", Color.parseColor(if (active) "#3A2610" else "#1E1E1E"))

                val toggleIntent = Intent(context, HsAppWidget::class.java).apply { action = ACTION_TOGGLE }
                val pi = PendingIntent.getBroadcast(
                    context, 10, toggleIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, pi)
                mgr.updateAppWidget(id, views)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE) {
            val prefs = context.getSharedPreferences("hs_ov", Context.MODE_PRIVATE)
            if (OverlayService.isRunning) {
                prefs.edit().putBoolean("enabled", false).apply()
                context.stopService(Intent(context, OverlayService::class.java))
                context.startService(Intent(context, ReconnectVpnService::class.java).setAction("STOP"))
            } else {
                if (!Settings.canDrawOverlays(context) || VpnService.prepare(context) != null) {
                    val launch = Intent(context, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(launch)
                    return
                }
                prefs.edit().putBoolean("enabled", true).apply()
                context.startService(Intent(context, ReconnectVpnService::class.java).setAction("START"))
                val ov = Intent(context, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(ov) else context.startService(ov)
            }
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                updateAllWidgets(context)
            }, 250)
        }
    }
}
