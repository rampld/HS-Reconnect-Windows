package com.rampld.hsreconnect

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val appVersion = "1.0.1"
    private val githubRepo = "rampld" + "/" + "HS-reconnector"
    private val hsPackage = "com.blizzard.wtcg.hearthstone"

    private val isRu: Boolean
        get() = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
        val lastCrash = prefs.getString("last_crash", null)
        if (!lastCrash.isNullOrEmpty()) {
            prefs.edit().remove("last_crash").apply()
            AlertDialog.Builder(this)
                .setTitle("Crash Report")
                .setMessage(lastCrash)
                .setPositiveButton("OK", null)
                .show()
        }
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            prefs.edit().putString("last_crash", android.util.Log.getStackTraceString(e)).commit()
            android.os.Process.killProcess(android.os.Process.myPid())
        }

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 101)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#181818"))
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "HS Reconnect v$appVersion"
            textSize = 24f
            setTextColor(Color.parseColor("#F5E6C8"))
            gravity = Gravity.CENTER
        }

        val hint = TextView(this).apply {
            text = if (isRu)
                "1. Разрешите показ поверх окон\n2. Подтвердите локальный VPN\n3. Запустите Hearthstone"
            else
                "1. Allow display over other apps\n2. Confirm local VPN\n3. Launch Hearthstone"
            textSize = 15f
            setTextColor(Color.parseColor("#CCCCCC"))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 40)
        }

        val startBtn = Button(this).apply {
            text = if (isRu) "ЗАПУСТИТЬ ОВЕРЛЕЙ" else "START OVERLAY"
            textSize = 16f
            setBackgroundColor(Color.parseColor("#C95B00"))
            setTextColor(Color.WHITE)
            setPadding(40, 24, 40, 24)
            setOnClickListener {
                if (hasActiveExternalVpn()) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(if (isRu) "Обнаружен активный VPN" else "Active VPN Detected")
                        .setMessage(if (isRu) "В Android одновременно может работать только один VPN. Запуск HS Reconnect отключит ваш текущий VPN. Продолжить?" else "Android allows only one active VPN at a time. Starting HS Reconnect will disconnect your current VPN. Continue?")
                        .setPositiveButton(if (isRu) "Продолжить" else "Continue") { _, _ -> checkPermissionsAndStart() }
                        .setNegativeButton(if (isRu) "Отмена" else "Cancel", null)
                        .show()
                } else {
                    checkPermissionsAndStart()
                }
            }
        }

        val optimizeBtn = Button(this).apply {
            text = if (isRu) "ОПТИМИЗИРОВАТЬ ИГРУ" else "OPTIMIZE GAME"
            textSize = 14f
            setBackgroundColor(Color.parseColor("#2E6B4E"))
            setTextColor(Color.WHITE)
            setPadding(32, 18, 32, 18)
            setOnClickListener { optimizeGame() }
        }

        val updateBtn = Button(this).apply {
            text = if (isRu) "ПРОВЕРИТЬ ОБНОВЛЕНИЯ" else "CHECK FOR UPDATES"
            textSize = 14f
            setBackgroundColor(Color.parseColor("#2B4C7E"))
            setTextColor(Color.WHITE)
            setPadding(32, 18, 32, 18)
            setOnClickListener { checkForUpdates(silent = false) }
        }

        val stopBtn = Button(this).apply {
            text = if (isRu) "ОСТАНОВИТЬ" else "STOP"
            textSize = 14f
            setBackgroundColor(Color.parseColor("#333333"))
            setTextColor(Color.LTGRAY)
            setPadding(32, 18, 32, 18)
            setOnClickListener {
                getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).remove("x").remove("y").remove("dot_x").remove("dot_y").putBoolean("locked", false).apply()
                try { stopService(Intent(this@MainActivity, OverlayService::class.java)) } catch (_: Exception) {}
                try { startService(Intent(this@MainActivity, ReconnectVpnService::class.java).setAction("STOP")) } catch (_: Exception) {}
            }
        }

        val glowCheck = CheckBox(this).apply {
            text = if (isRu) "Подсветка кнопки RECONNECT" else "RECONNECT Button Glow"
            textSize = 14f
            setTextColor(Color.parseColor("#E0E0E0"))
            isChecked = prefs.getBoolean("glow_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("glow_enabled", checked).apply()
            }
        }

        val concedeCheck = CheckBox(this).apply {
            text = if (isRu) "Уведомление-шутка при сдаче" else "Concede Joke Notification"
            textSize = 14f
            setTextColor(Color.parseColor("#E0E0E0"))
            isChecked = prefs.getBoolean("concede_joke", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("concede_joke", checked).apply()
            }
        }

        root.addView(title)
        root.addView(hint)
        root.addView(startBtn)
        root.addView(TextView(this).apply { height = 20 })
        root.addView(optimizeBtn)
        root.addView(TextView(this).apply { height = 20 })
        root.addView(updateBtn)
        root.addView(TextView(this).apply { height = 20 })
        root.addView(stopBtn)
        root.addView(TextView(this).apply { height = 24 })
        root.addView(glowCheck)
        root.addView(concedeCheck)
        val scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(Color.parseColor("#181818")); addView(root) }
        setContentView(scroll)

        try {
            val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val req = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS).setConstraints(constraints).build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork("hs_bg_update_check", ExistingPeriodicWorkPolicy.KEEP, req)
        } catch (_: Exception) {}

        val pushTag = intent?.getStringExtra("auto_update_tag")
        if (!pushTag.isNullOrEmpty()) {
            intent?.removeExtra("auto_update_tag")
            downloadAndInstallApk(pushTag)
        } else {
            checkForUpdates(silent = true)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        val pushTag = intent?.getStringExtra("auto_update_tag")
        if (!pushTag.isNullOrEmpty()) {
            intent?.removeExtra("auto_update_tag")
            downloadAndInstallApk(pushTag)
        }
    }

    private fun hasActiveExternalVpn(): Boolean {
        return try {
            if (ReconnectVpnService.isVpnActive) return false
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            if (Build.VERSION.SDK_INT >= 23) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } else false
        } catch (_: Exception) {
            false
        }
    }

    private fun deleteDirRecursive(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                freed += deleteDirRecursive(child)
                child.delete()
            } else {
                val len = child.length()
                if (child.delete()) freed += len
            }
        }
        return freed
    }

    private fun optimizeGame() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memBefore = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memBefore)

        // 1. Очищаем собственный кэш и старые APK
        var freedCacheBytes = deleteDirRecursive(cacheDir) + deleteDirRecursive(externalCacheDir)
        val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        dlDir?.listFiles()?.forEach { f ->
            if (f.name.startsWith("HS_Reconnect_Android_") && f.name.endsWith(".apk")) {
                val len = f.length()
                if (f.delete()) freedCacheBytes += len
            }
        }

        // 2. Выгружаем лишние фоновые процессы для освобождения ОЗУ под Hearthstone
        try {
            val installed = packageManager.getInstalledApplications(0)
            for (app in installed) {
                val pkg = app.packageName
                if (pkg != packageName && pkg != hsPackage && !pkg.startsWith("com.android.") && !pkg.startsWith("android")) {
                    try { am?.killBackgroundProcesses(pkg) } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        System.runFinalization()
        System.gc()

        val memAfter = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memAfter)
        val freedRamMb = ((memAfter.availMem - memBefore.availMem) / (1024.0 * 1024.0)).coerceAtLeast(0.0)
        val availRamGb = String.format(Locale.US, "%.1f", memAfter.availMem / (1024.0 * 1024.0 * 1024.0))
        val freedCacheMb = String.format(Locale.US, "%.1f", freedCacheBytes / (1024.0 * 1024.0))

        val hsInstalled = try {
            packageManager.getPackageInfo(hsPackage, 0)
            true
        } catch (_: Exception) {
            false
        }

        if (hsInstalled) {
            val title = if (isRu) "Оптимизация завершена" else "Optimization Complete"
            val msg = if (isRu)
                "• Освобождено ОЗУ: ${String.format(Locale.US, "%.0f", freedRamMb)} МБ (свободно $availRamGb ГБ)
" +
                "• Удалено временных файлов: $freedCacheMb МБ

" +
                "Android запрещает удалять кэш других игр автоматически. Нажмите «Очистить кэш HS», а в открывшемся окне выберите:
Память → Очистить кэш (НЕ нажимайте «Очистить данные»!)."
            else
                "• RAM freed: ${String.format(Locale.US, "%.0f", freedRamMb)} MB ($availRamGb GB free)
" +
                "• Temp files removed: $freedCacheMb MB

" +
                "Android restricts apps from clearing another app's cache directly. Tap \"Open HS Storage\", then select:
Storage → Clear cache (do NOT tap Clear data!)."

            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(if (isRu) "Очистить кэш HS" else "Open HS Storage") { _, _ ->
                    try {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$hsPackage")))
                    } catch (_: Exception) {}
                }
                .setNeutralButton(if (isRu) "Запустить игру" else "Launch Game") { _, _ ->
                    packageManager.getLaunchIntentForPackage(hsPackage)?.let { startActivity(it) }
                }
                .setNegativeButton(if (isRu) "Закрыть" else "Close", null)
                .show()
        } else {
            val msg = if (isRu)
                "Освобождено ОЗУ: ${String.format(Locale.US, "%.0f", freedRamMb)} МБ (свободно $availRamGb ГБ). Hearthstone не установлен."
            else
                "RAM freed: ${String.format(Locale.US, "%.0f", freedRamMb)} MB ($availRamGb GB free). Hearthstone not installed."
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun parseVersion(tag: String): List<Int> {
        return tag.trim().removePrefix("v").removePrefix("V").split(".")
            .map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = parseVersion(remote); val l = parseVersion(local)
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }; val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun checkForUpdates(silent: Boolean) {
        Thread {
            try {
                val url = URL("https://github.com" + "/" + githubRepo + "/releases/latest")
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
                if (latestTag.isEmpty()) return@Thread

                if (!isNewer(latestTag, appVersion)) {
                    if (!silent) runOnUiThread {
                        val msg = if (isRu) "Установлена актуальная версия ($appVersion)" else "Latest version installed ($appVersion)"
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    }
                    return@Thread
                }

                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle(if (isRu) "Доступно обновление $latestTag" else "Update available $latestTag")
                        .setMessage(if (isRu) "Скачать и установить новую версию сейчас?" else "Download and install the new version now?")
                        .setPositiveButton(if (isRu) "Да" else "Yes") { _, _ -> downloadAndInstallApk(latestTag) }
                        .setNegativeButton(if (isRu) "Позже" else "Later", null)
                        .show()
                }
            } catch (e: Exception) {
                if (!silent) runOnUiThread {
                    val msg = if (isRu) "Ошибка проверки: ${e.message}" else "Check failed: ${e.message}"
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun downloadAndInstallApk(tag: String) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            Toast.makeText(this, if (isRu) "Разрешите установку из этого источника и нажмите снова" else "Allow install from this source and try again", Toast.LENGTH_LONG).show()
            return
        }

        val apkUrl = "https://github.com" + "/" + githubRepo + "/releases/download/$tag/HS_Reconnect_Android.apk"
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("HS Reconnect Android $tag")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "HS_Reconnect_Android_$tag.apk")

        val downloadId = dm.enqueue(req)
        Toast.makeText(this, if (isRu) "Загрузка началась (см. шторку)..." else "Downloading in notification bar...", Toast.LENGTH_SHORT).show()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) ?: -1
                if (id == downloadId) {
                    try { unregisterReceiver(this) } catch (_: Exception) {}
                    val uri = dm.getUriForDownloadedFile(downloadId) ?: return
                    val install = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(install)
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    private fun checkPermissionsAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 102)
            return
        }
        val vpnIntent = try { VpnService.prepare(this) } catch (_: Exception) { null }
        if (vpnIntent != null) startActivityForResult(vpnIntent, 103) else launchServices()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 102 || requestCode == 103) checkPermissionsAndStart()
    }

    private fun launchServices() {
        try {
            getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
            val ov = Intent(this, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(ov) else startService(ov)
            startService(Intent(this, ReconnectVpnService::class.java).setAction("START"))

            val hsLaunch = packageManager.getLaunchIntentForPackage(hsPackage)
            if (hsLaunch != null) {
                Toast.makeText(this, if (isRu) "Оверлей активен! Запускаем Hearthstone..." else "Overlay active! Launching Hearthstone...", Toast.LENGTH_SHORT).show()
                Handler(Looper.getMainLooper()).postDelayed({
                    try { startActivity(hsLaunch) } catch (_: Exception) {}
                }, 400)
            } else {
                Toast.makeText(this, if (isRu) "Оверлей запущен! Откройте Hearthstone." else "Overlay started! Open Hearthstone.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Start error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
