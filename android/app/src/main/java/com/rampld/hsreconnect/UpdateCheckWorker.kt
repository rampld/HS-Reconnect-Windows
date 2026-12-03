package com.rampld.hsreconnect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class UpdateCheckWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try {
            val pm = applicationContext.packageManager
            val localVer = pm.getPackageInfo(applicationContext.packageName, 0).versionName ?: return Result.success()
            val repo = "rampld" + "/" + "HS-Reconnect-Windows-Android"
            val url = URL("https://github.com" + "/" + repo + "/releases/latest")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            conn.responseCode
            val finalUrl = conn.url.toString()
            conn.disconnect()

            val latestTag = finalUrl.substringAfter("/releases/tag/", "").trim('/')
            if (latestTag.isEmpty()) return Result.success()

            val cleanRemote = latestTag.removePrefix("v").removePrefix("V")
            val cleanLocal = localVer.trim().removePrefix("v").removePrefix("V")
            if (cleanRemote == cleanLocal) return Result.success()

            val prefs = applicationContext.getSharedPreferences("hs_ov", Context.MODE_PRIVATE)
            if (prefs.getString("notified_tag", "") == latestTag) return Result.success()
            prefs.edit().putString("notified_tag", latestTag).apply()

            showPush(latestTag)
        } catch (_: Exception) {}
        return Result.success()
    }

    private fun showPush(tag: String) {
        val isRu = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")
        val chId = "hs_upd_push_ch"
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val chName = if (isRu) "Обновления HS Reconnect" else "HS Reconnect Updates"
            val ch = NotificationChannel(chId, chName, NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("auto_update_tag", tag)
        }
        val pi = PendingIntent.getActivity(
            applicationContext, 77, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isRu) "Вышло новое обновление ($tag)" else "New update available ($tag)"
        val text = if (isRu) "Нажми, чтобы установить" else "Tap to install now"

        val notif = Notification.Builder(applicationContext, chId)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(77, notif)
    }
}
