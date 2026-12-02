package com.rampld.hsreconnect

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.*
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class OverlayService : Service() {
    companion object {
        @Volatile var isRunning = false
        @Volatile var onConcedeDetected: (() -> Unit)? = null
        private const val HS_PKG = "com.blizzard.wtcg.hearthstone"
    }

    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var btnText: TextView
    private lateinit var lockBtn: TextView
    private lateinit var params: WindowManager.LayoutParams
    private var isLocked = false
    private var isPaused = false
    private var isBusy = false
    private var isDragging = false
    private var uiScale = 1.0f
    private val handler = Handler(Looper.getMainLooper())
    private var waveStep = -3
    private var menuLoadedTime = 0L
    private var lastForegroundPkg = ""

    private val isRu: Boolean
        get() = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "TOGGLE_PAUSE" -> {
                isPaused = !isPaused
                if (isPaused) rootView.visibility = View.GONE
                startForegroundNotif()
            }
            "RESTART_ALL" -> {
                isPaused = false
                isBusy = false
                lastForegroundPkg = ""
                menuLoadedTime = 0L
                rootView.visibility = View.GONE
                startService(Intent(this, ReconnectVpnService::class.java).setAction("RESTART"))
                startForegroundNotif()
            }
            "STOP_ALL" -> {
                getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                startService(Intent(this, ReconnectVpnService::class.java).setAction("STOP"))
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        onConcedeDetected = {
            handler.post {
                if (!isBusy && rootView.visibility == View.VISIBLE) {
                    showConcedeEasterEgg()
                }
            }
        }
        try {
            startForegroundNotif()
            wm = getSystemService(WINDOW_SERVICE) as WindowManager

            val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
            isLocked = prefs.getBoolean("locked", false)
            uiScale = prefs.getFloat("scale", 1.0f)

            rootView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.parseColor("#E01E1E1E"))
                visibility = View.GONE
            }

            btnText = TextView(this).apply {
                text = "RECONNECT"
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#F5E6C8"))
                setBackgroundColor(Color.parseColor("#2B2B2B"))
            }

            lockBtn = TextView(this).apply {
                text = if (isLocked) "🔒" else "🔓"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor(if (isLocked) "#1E7E34" else "#C95B00"))
                setOnClickListener {
                    isLocked = !isLocked
                    text = if (isLocked) "🔒" else "🔓"
                    setBackgroundColor(Color.parseColor(if (isLocked) "#1E7E34" else "#C95B00"))
                    prefs.edit().putBoolean("locked", isLocked).apply()
                }
            }

            applyScale(uiScale)
            rootView.addView(btnText)
            rootView.addView(lockBtn)

            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
            params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }

            if (prefs.contains("x") && prefs.contains("y")) {
                params.x = prefs.getInt("x", 100)
                params.y = prefs.getInt("y", 100)
                clampToScreen()
            } else {
                setBottomRightPosition()
            }

            val scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (isLocked) return false
                    uiScale = (uiScale * detector.scaleFactor).coerceIn(0.6f, 2.5f)
                    applyScale(uiScale)
                    wm.updateViewLayout(rootView, params)
                    prefs.edit().putFloat("scale", uiScale).apply()
                    return true
                }
            })

            var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f
            var moved = false; var wasScaling = false

            btnText.setOnTouchListener { _, ev ->
                scaleDetector.onTouchEvent(ev)
                if (scaleDetector.isInProgress || ev.pointerCount > 1) {
                    wasScaling = true
                    isDragging = false
                    return@setOnTouchListener true
                }
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x; initY = params.y
                        touchX = ev.rawX; touchY = ev.rawY
                        moved = false; wasScaling = false; isDragging = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!wasScaling && !isLocked) {
                            val dx = (ev.rawX - touchX).toInt()
                            val dy = (ev.rawY - touchY).toInt()
                            if (moved || kotlin.math.abs(dx) > 4 || kotlin.math.abs(dy) > 4) {
                                moved = true
                                isDragging = true
                                params.x = initX + dx
                                params.y = initY + dy
                                wm.updateViewLayout(rootView, params)
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        if (moved) {
                            clampToScreen()
                            wm.updateViewLayout(rootView, params)
                            prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                        } else if (!wasScaling && !isBusy && ev.actionMasked == MotionEvent.ACTION_UP) {
                            triggerReconnect()
                        }
                        true
                    }
                    else -> false
                }
            }

            rootView.visibility = View.VISIBLE
            wm.addView(rootView, params)
            handler.postDelayed({
                if (!ReconnectVpnService.isHsTrafficActive()) rootView.visibility = View.GONE
            }, 1500)
            handler.postDelayed(visibilityCheckRunnable, 1600)
            handler.post(continuousWaveRunnable)
        } catch (e: Exception) {
            Toast.makeText(this, "Overlay error: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun applyScale(s: Float) {
        btnText.textSize = 13f * s
        btnText.setPadding((24 * s).toInt(), (12 * s).toInt(), (24 * s).toInt(), (12 * s).toInt())
        lockBtn.textSize = 13f * s
        lockBtn.setPadding((15 * s).toInt(), (12 * s).toInt(), (15 * s).toInt(), (12 * s).toInt())
    }

    private fun setBottomRightPosition() {
        val dm = resources.displayMetrics
        val screenW = maxOf(dm.widthPixels, dm.heightPixels)
        val screenH = minOf(dm.widthPixels, dm.heightPixels)
        val density = dm.density.takeIf { it > 0f } ?: 2.5f

        rootView.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val ovW = rootView.measuredWidth.takeIf { it > 0 } ?: (160 * density).toInt()
        val ovH = rootView.measuredHeight.takeIf { it > 0 } ?: (42 * density).toInt()

        val marginRight = (24 * density).toInt()
        val marginBottom = (22 * density).toInt()

        params.x = (screenW - ovW - marginRight).coerceAtLeast(10)
        params.y = (screenH - ovH - marginBottom).coerceAtLeast(10)
    }

    private fun clampToScreen() {
        val dm = resources.displayMetrics
        val screenW = maxOf(dm.widthPixels, dm.heightPixels)
        val screenH = minOf(dm.widthPixels, dm.heightPixels)
        val w = rootView.width.takeIf { it > 0 } ?: 160
        val h = rootView.height.takeIf { it > 0 } ?: 60
        params.x = params.x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenH - h).coerceAtLeast(0))
    }

    private fun isHearthstoneInForeground(): Boolean {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return true
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 86_400_000L, now)
        val event = UsageEvents.Event()
        var foundAny = false
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastForegroundPkg = event.packageName ?: ""
                foundAny = true
            }
        }
        if (!foundAny) {
            lastForegroundPkg = ""
            return true
        }
        return lastForegroundPkg == HS_PKG
    }

    private fun renderWaveText(word: String, step: Int) {
        val span = SpannableString(word)
        val baseColor = Color.parseColor("#9E8A68")
        val glowColors = intArrayOf(
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#FFD700"),
            Color.parseColor("#FF9800"),
            Color.parseColor("#D4A045")
        )
        for (i in word.indices) {
            val dist = kotlin.math.abs(i - step)
            val color = if (dist < glowColors.size) glowColors[dist] else baseColor
            span.setSpan(ForegroundColorSpan(color), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        btnText.setShadowLayer(8f, 0f, 0f, Color.parseColor("#AAFF9800"))
        btnText.text = span
    }

    private val continuousWaveRunnable = object : Runnable {
        override fun run() {
            val word = "RECONNECT"
            if (!isBusy && !isDragging && rootView.visibility == View.VISIBLE) {
                renderWaveText(word, waveStep)
                waveStep++
                if (waveStep > word.length + 3) waveStep = -3
            }
            handler.postDelayed(this, 65)
        }
    }

    private val visibilityCheckRunnable = object : Runnable {
        override fun run() {
            if (isPaused) {
                if (rootView.visibility == View.VISIBLE) rootView.visibility = View.GONE
                handler.postDelayed(this, 250)
                return
            }

            val enabled = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("enabled", false)
            if (enabled && !ReconnectVpnService.isVpnActive) {
                try { startService(Intent(this@OverlayService, ReconnectVpnService::class.java).setAction("START")) } catch (_: Exception) {}
            }

            val inForeground = isHearthstoneInForeground()
            val hsActive = ReconnectVpnService.isHsTrafficActive()
            val menuReady = ReconnectVpnService.isMenuReady

            if (inForeground && hsActive && menuReady) {
                if (menuLoadedTime == 0L) menuLoadedTime = System.currentTimeMillis()
                if (System.currentTimeMillis() - menuLoadedTime >= 3000L) {
                    if (rootView.visibility != View.VISIBLE) {
                        clampToScreen()
                        wm.updateViewLayout(rootView, params)
                        rootView.visibility = View.VISIBLE
                    }
                }
            } else {
                if (!inForeground) menuLoadedTime = 0L
                if (rootView.visibility == View.VISIBLE) {
                    rootView.visibility = View.GONE
                }
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun triggerReconnect() {
        isBusy = true
        btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = "RESETTING..."
        btnText.setTextColor(Color.WHITE)
        btnText.setBackgroundColor(Color.parseColor("#C95B00"))
        startService(Intent(this, ReconnectVpnService::class.java).setAction("RESET"))
        handler.postDelayed({
            btnText.text = "DONE!"
            btnText.setBackgroundColor(Color.parseColor("#1E7E34"))
            handler.postDelayed({
                btnText.text = "RECONNECT"
                btnText.setTextColor(Color.parseColor("#F5E6C8"))
                btnText.setBackgroundColor(Color.parseColor("#2B2B2B"))
                isBusy = false
            }, 900)
        }, 500)
    }

    private fun showConcedeEasterEgg() {
        isBusy = true
        btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = if (isRu) "лох :)" else "loser :)"
        btnText.setTextColor(Color.WHITE)
        btnText.setBackgroundColor(Color.parseColor("#6F42C1"))
        handler.postDelayed({
            btnText.text = "RECONNECT"
            btnText.setTextColor(Color.parseColor("#F5E6C8"))
            btnText.setBackgroundColor(Color.parseColor("#2B2B2B"))
            isBusy = false
        }, 3000)
    }

    private fun startForegroundNotif() {
        val chId = "hs_ov_ch"
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(chId, "HS Reconnect", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val pauseIntent = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction("TOGGLE_PAUSE"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val restartIntent = PendingIntent.getService(
            this, 2, Intent(this, OverlayService::class.java).setAction("RESTART_ALL"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 3, Intent(this, OverlayService::class.java).setAction("STOP_ALL"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseText = if (isPaused) (if (isRu) "Возобновить" else "Resume") else (if (isRu) "Пауза" else "Pause")
        val restartText = if (isRu) "Перезагрузка" else "Restart"
        val stopText = if (isRu) "Выключить" else "Turn Off"

        val notif = Notification.Builder(this, chId)
            .setContentTitle("HS Reconnect")
            .setContentText(if (isPaused) (if (isRu) "На паузе" else "Paused") else (if (isRu) "Активен" else "Active"))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .addAction(Notification.Action.Builder(null, pauseText, pauseIntent).build())
            .addAction(Notification.Action.Builder(null, restartText, restartIntent).build())
            .addAction(Notification.Action.Builder(null, stopText, stopIntent).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notif)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        onConcedeDetected = null
        handler.removeCallbacksAndMessages(null)
        if (::rootView.isInitialized) {
            try { wm.removeView(rootView) } catch (_: Exception) {}
        }
    }
}
