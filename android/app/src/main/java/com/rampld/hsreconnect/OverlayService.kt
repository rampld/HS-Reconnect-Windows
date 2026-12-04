package com.rampld.hsreconnect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class OverlayService : Service() {

    companion object {
        @Volatile
        var isRunning = false
        var onConcedeDetected: (() -> Unit)? = null
        private const val HS_PKG = "com.blizzard.wtcg.hearthstone"
    }

    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var btnText: TextView
    private lateinit var lockBtn: TextView
    private lateinit var params: WindowManager.LayoutParams

    private lateinit var vpnDotView: View
    private lateinit var vpnDotParams: WindowManager.LayoutParams
    private var lastDotGreen: Boolean? = null
    private var lastDotClickTime = 0L

    private lateinit var scaleDetector: ScaleGestureDetector
    private var scaleFactor = 1.0f
    private var isLocked = false
    private var isBusy = false
    private var isDragging = false
    private var isPaused = false
    private var waveStep = 0
    private var menuLoadedTime = 0L
    private var serviceStartTime = 0L
    private var lastHsSeenTime = 0L
    private var hasSeenHsInSession = false
    private var lastForegroundPkg = ""
    private val handler = Handler(Looper.getMainLooper())

    private val isRu: Boolean
        get() = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotif()
        when (intent?.action) {
            "TOGGLE_PAUSE" -> {
                isPaused = !isPaused
                if (isPaused) {
                    if (::rootView.isInitialized) rootView.visibility = View.GONE
                    if (::vpnDotView.isInitialized) vpnDotView.visibility = View.GONE
                }
                startForegroundNotif()
            }
            "RESTART_ALL" -> {
                isPaused = false
                try {
                    val vIntent = Intent(this, ReconnectVpnService::class.java).setAction("START")
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(vIntent) else startService(vIntent)
                } catch (_: Exception) {}
                startForegroundNotif()
            }
            "STOP_ALL" -> {
                getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                try {
                    startService(Intent(this, ReconnectVpnService::class.java).setAction("STOP"))
                } catch (_: Exception) {}
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
    override fun onCreate() {
        super.onCreate()
        startForegroundNotif()
        isRunning = true
        serviceStartTime = System.currentTimeMillis()
        lastHsSeenTime = serviceStartTime

        try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager

            val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
            isLocked = prefs.getBoolean("locked", false)
            scaleFactor = prefs.getFloat("scale", 1.0f)

            rootView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.parseColor("#181818"))
                setPadding(4, 4, 4, 4)
                visibility = View.GONE
            }

            btnText = TextView(this).apply {
                text = "RECONNECT"
                textSize = 13f
                typeface = Typeface.SERIF
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#F5E6C8"))
                setBackgroundColor(Color.parseColor("#2B2B2B"))
                setPadding(24, 12, 24, 12)
            }

            lockBtn = TextView(this).apply {
                text = if (isLocked) "🔒" else "🔓"
                textSize = 13f
                setTextColor(Color.WHITE)
                setBackgroundColor(if (isLocked) Color.parseColor("#1E7E34") else Color.parseColor("#C95B00"))
                setPadding(15, 12, 15, 12)
            }

            val sep = View(this).apply { setBackgroundColor(Color.parseColor("#181818")) }

            rootView.addView(btnText)
            rootView.addView(sep, LinearLayout.LayoutParams(4, LinearLayout.LayoutParams.MATCH_PARENT))
            rootView.addView(lockBtn)

            applyScale(scaleFactor)

            val overlayType = if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

            params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (prefs.contains("x") && prefs.contains("y")) {
                    x = prefs.getInt("x", 100)
                    y = prefs.getInt("y", 100)
                } else {
                    setBottomRightPosition()
                }
            }

            setupMainTouch()
            wm.addView(rootView, params)
            setupVpnDot(overlayType, prefs)

            onConcedeDetected = {
                handler.post {
                    val jokeOn = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("concede_joke", true)
                    if (jokeOn && !isBusy && rootView.visibility == View.VISIBLE) {
                        showConcedeEasterEgg()
                    }
                }
            }

            handler.post(continuousWaveRunnable)
            handler.postDelayed(updateCheckRunnable, 10_000L)
            handler.post(visibilityCheckRunnable)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun setupMainTouch() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isLocked) return false
                scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(0.65f, 2.3f)
                applyScale(scaleFactor)
                clampToScreen()
                safeUpdateLayout(rootView, params)
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putFloat("scale", scaleFactor).apply()
            }
        })

        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false

        btnText.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (event.pointerCount > 1) { isDragging = true; return@setOnTouchListener true }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = params.x; startY = params.y; touchX = event.rawX; touchY = event.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt(); val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 14 || kotlin.math.abs(dy) > 14) { moved = true; isDragging = true }
                    if (!isLocked && moved) { params.x = startX + dx; params.y = startY + dy; clampToScreen(); safeUpdateLayout(rootView, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved && !isLocked) {
                        getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putInt("x", params.x).putInt("y", params.y).apply()
                    } else if (!moved && event.actionMasked == MotionEvent.ACTION_UP && !isBusy) {
                        triggerReconnect()
                    }
                    isDragging = false; true
                }
                else -> false
            }
        }

        lockBtn.setOnClickListener {
            isLocked = !isLocked
            lockBtn.text = if (isLocked) "🔒" else "🔓"
            lockBtn.setBackgroundColor(if (isLocked) Color.parseColor("#1E7E34") else Color.parseColor("#C95B00"))
            getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("locked", isLocked).apply()
        }
    }
    private fun setupVpnDot(overlayType: Int, prefs: android.content.SharedPreferences) {
        val dm = resources.displayMetrics
        val density = dm.density.takeIf { it > 0f } ?: 2.5f
        val dotSize = (18 * density).toInt().coerceAtLeast(36)

        vpnDotView = View(this).apply { visibility = View.GONE; elevation = 8f }
        updateVpnDotColor(ReconnectVpnService.isVpnActive)

        val screenH = minOf(dm.widthPixels, dm.heightPixels)

        vpnDotParams = WindowManager.LayoutParams(
            dotSize, dotSize, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (prefs.contains("dot_x") && prefs.contains("dot_y")) {
                x = prefs.getInt("dot_x", (88 * density).toInt())
                y = prefs.getInt("dot_y", (screenH - 48 * density).toInt())
            } else {
                x = (88 * density).toInt()
                y = (screenH - 48 * density).toInt().coerceAtLeast(10)
            }
        }

        var dStartX = 0; var dStartY = 0; var dTouchX = 0f; var dTouchY = 0f; var dMoved = false

        vpnDotView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dStartX = vpnDotParams.x; dStartY = vpnDotParams.y; dTouchX = event.rawX; dTouchY = event.rawY; dMoved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - dTouchX).toInt(); val dy = (event.rawY - dTouchY).toInt()
                    if (kotlin.math.abs(dx) > 14 || kotlin.math.abs(dy) > 14) dMoved = true
                    if (!isLocked && dMoved) { vpnDotParams.x = dStartX + dx; vpnDotParams.y = dStartY + dy; clampDotToScreen(); safeUpdateLayout(vpnDotView, vpnDotParams) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dMoved && !isLocked) {
                        getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putInt("dot_x", vpnDotParams.x).putInt("dot_y", vpnDotParams.y).apply()
                    } else if (!dMoved) {
                        onVpnDotClicked()
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(vpnDotView, vpnDotParams)
    }

    private fun updateVpnDotColor(isGreen: Boolean) {
        if (lastDotGreen == isGreen) return
        lastDotGreen = isGreen
        vpnDotView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isGreen) Color.parseColor("#00E676") else Color.parseColor("#FF1744"))
            setStroke(3, Color.parseColor("#181818"))
        }
    }

    private fun clampDotToScreen() {
        val dm = resources.displayMetrics
        val screenW = maxOf(dm.widthPixels, dm.heightPixels)
        val screenH = minOf(dm.widthPixels, dm.heightPixels)
        val size = vpnDotParams.width.takeIf { it > 0 } ?: 44
        vpnDotParams.x = vpnDotParams.x.coerceIn(0, (screenW - size).coerceAtLeast(0))
        vpnDotParams.y = vpnDotParams.y.coerceIn(0, (screenH - size).coerceAtLeast(0))
    }

    private fun animateDotPress() {
        vpnDotView.animate().cancel()
        vpnDotView.animate().scaleX(0.74f).scaleY(0.74f).setDuration(75L).withEndAction {
            vpnDotView.animate().scaleX(1.10f).scaleY(1.10f).setDuration(90L).withEndAction {
                vpnDotView.animate().scaleX(1.0f).scaleY(1.0f).setDuration(75L).start()
            }.start()
        }.start()
    }

    private fun playDuckQuack() {
        Thread {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22050
                val numSamples = (sampleRate * 0.36).toInt()
                val pcm = ShortArray(numSamples)
                var phase = 0.0; var y1 = 0.0; var y2 = 0.0; var z1 = 0.0; var z2 = 0.0
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    val (localT, sylDur, active) = when {
                        t < 0.14 -> Triple(t, 0.14, true)
                        t < 0.17 -> Triple(0.0, 0.03, false)
                        else -> Triple(t - 0.17, 0.19, true)
                    }
                    if (!active) { pcm[i] = 0; continue }
                    val p = (localT / sylDur).coerceIn(0.0, 1.0)
                    val env = when { p < 0.10 -> p / 0.10; p < 0.70 -> 1.0 - 0.20 * ((p - 0.10) / 0.60); else -> 0.80 * (1.0 - (p - 0.70) / 0.30) }
                    val f0 = (320.0 - 125.0 * p * p) * (1.0 + 0.04 * kotlin.math.sin(2.0 * Math.PI * 55.0 * t))
                    phase += f0 / sampleRate
                    if (phase >= 1.0) phase -= 1.0
                    val glottal = (2.0 * phase - 1.0) + 0.5 * kotlin.math.sin(2.0 * Math.PI * phase)
                    val beakOpen = kotlin.math.sin(Math.PI * Math.pow(p, 0.7))
                    val f1 = 620.0 + 680.0 * beakOpen; val f2 = 1450.0 + 550.0 * beakOpen
                    val r1 = 0.94; val w1 = 2.0 * Math.PI * f1 / sampleRate
                    val out1 = glottal + 2.0 * r1 * kotlin.math.cos(w1) * y1 - r1 * r1 * y2
                    y2 = y1; y1 = out1
                    val r2 = 0.92; val w2 = 2.0 * Math.PI * f2 / sampleRate
                    val out2 = glottal + 2.0 * r2 * kotlin.math.cos(w2) * z1 - r2 * r2 * z2
                    z2 = z1; z1 = out2
                    pcm[i] = (((out1 * 0.11 + out2 * 0.08) * env) * 24000.0).toInt().coerceIn(-32767, 32767).toShort()
                }
                val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                val format = AudioFormat.Builder().setEncoding(2).setSampleRate(sampleRate).setChannelMask(4).build()
                track = AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format).setBufferSizeInBytes(pcm.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
                track.write(pcm, 0, pcm.size); track.play(); Thread.sleep(420)
            } catch (_: Exception) {
            } finally {
                try { track?.stop() } catch (_: Exception) {}
                try { track?.release() } catch (_: Exception) {}
            }
        }.start()
    }
    private fun onVpnDotClicked() {
        val now = System.currentTimeMillis()
        if (now - lastDotClickTime < 220L) return
        lastDotClickTime = now
        animateDotPress()
        if (lastDotGreen != false) { playDuckQuack(); return }
        val prep = try { VpnService.prepare(this) } catch (_: Exception) { null }
        if (prep == null) {
            try {
                val vIntent = Intent(this, ReconnectVpnService::class.java).setAction("START")
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(vIntent) else startService(vIntent)
                Toast.makeText(this, if (isRu) "Сторонний VPN отключён, реконнектор включён!" else "External VPN disconnected, reconnector restored!", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) { openVpnSettingsFallback() }
        } else { openVpnSettingsFallback() }
    }

    private fun openVpnSettingsFallback() {
        try { startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
            try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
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
        params.x = (screenW - ovW - (24 * density).toInt()).coerceAtLeast(10)
        params.y = (screenH - ovH - (22 * density).toInt()).coerceAtLeast(10)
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
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) { lastForegroundPkg = event.packageName ?: ""; foundAny = true }
        }
        if (!foundAny) { lastForegroundPkg = ""; return true }
        return lastForegroundPkg == HS_PKG
    }

    private fun renderWaveText(word: String, step: Int) {
        val span = SpannableString(word)
        val baseColor = Color.parseColor("#9E8A68")
        val glowColors = intArrayOf(Color.parseColor("#FFFFFF"), Color.parseColor("#FFD700"), Color.parseColor("#FF9800"), Color.parseColor("#D4A045"))
        for (i in word.indices) {
            val dist = kotlin.math.abs(i - step)
            span.setSpan(ForegroundColorSpan(if (dist < glowColors.size) glowColors[dist] else baseColor), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        btnText.setShadowLayer(8f, 0f, 0f, Color.parseColor("#AAFF9800"))
        btnText.text = span
    }

    private val continuousWaveRunnable = object : Runnable {
        override fun run() {
            val word = "RECONNECT"
            val glowOn = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("glow_enabled", true)
            if (!isBusy && !isDragging && rootView.visibility == View.VISIBLE) {
                if (glowOn) {
                    renderWaveText(word, waveStep); waveStep++
                    if (waveStep > word.length + 3) waveStep = -3
                } else {
                    btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                    if (btnText.text.toString() != word || btnText.currentTextColor != Color.parseColor("#F5E6C8")) {
                        btnText.text = word; btnText.setTextColor(Color.parseColor("#F5E6C8"))
                    }
                }
            }
            handler.postDelayed(this, if (glowOn) 65L else 400L)
        }
    }

    private val visibilityCheckRunnable = object : Runnable {
        override fun run() {
            if (isPaused) {
                if (rootView.visibility == View.VISIBLE) rootView.visibility = View.GONE
                if (vpnDotView.visibility == View.VISIBLE) vpnDotView.visibility = View.GONE
                handler.postDelayed(this, 250); return
            }
            val vpnOk = ReconnectVpnService.isVpnActive
            updateVpnDotColor(vpnOk)
            val enabled = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("enabled", false)
            if (enabled && !vpnOk) {
                try {
                    val vIntent = Intent(this@OverlayService, ReconnectVpnService::class.java).setAction("START")
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(vIntent) else startService(vIntent)
                } catch (_: Exception) {}
            }
            val inForeground = isHearthstoneInForeground()
            val hsActive = ReconnectVpnService.isHsTrafficActive()
            val menuReady = ReconnectVpnService.isMenuReady
            val now = System.currentTimeMillis()
            if (hsActive || (inForeground && menuReady)) {
                hasSeenHsInSession = true; lastHsSeenTime = now
            } else if (enabled && vpnOk) {
                val idleTimeout = if (hasSeenHsInSession) 45_000L else 180_000L
                if (now - lastHsSeenTime > idleTimeout) {
                    getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    try { startService(Intent(this@OverlayService, ReconnectVpnService::class.java).setAction("STOP")) } catch (_: Exception) {}
                    stopSelf(); return
                }
            }
            if (inForeground && enabled && !vpnOk) {
                if (vpnDotView.visibility != View.VISIBLE) { clampDotToScreen(); safeUpdateLayout(vpnDotView, vpnDotParams); vpnDotView.visibility = View.VISIBLE }
                if (rootView.visibility == View.VISIBLE) rootView.visibility = View.GONE
                handler.postDelayed(this, 250); return
            }
            if (inForeground && hsActive && menuReady && vpnOk) {
                if (menuLoadedTime == 0L) menuLoadedTime = System.currentTimeMillis()
                if (System.currentTimeMillis() - menuLoadedTime >= 3000L) {
                    if (rootView.visibility != View.VISIBLE) { clampToScreen(); safeUpdateLayout(rootView, params); rootView.visibility = View.VISIBLE }
                    if (vpnDotView.visibility != View.VISIBLE) { clampDotToScreen(); safeUpdateLayout(vpnDotView, vpnDotParams); vpnDotView.visibility = View.VISIBLE }
                }
            } else {
                if (!inForeground) menuLoadedTime = 0L
                if (rootView.visibility == View.VISIBLE) rootView.visibility = View.GONE
                if (vpnDotView.visibility == View.VISIBLE) vpnDotView.visibility = View.GONE
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun triggerReconnect() {
        isBusy = true; btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = "RESETTING..."; btnText.setTextColor(Color.WHITE); btnText.setBackgroundColor(Color.parseColor("#C95B00"))
        startService(Intent(this, ReconnectVpnService::class.java).setAction("RESET"))
        handler.postDelayed({
            btnText.text = "DONE!"; btnText.setBackgroundColor(Color.parseColor("#1E7E34"))
            handler.postDelayed({
                btnText.text = "RECONNECT"; btnText.setTextColor(Color.parseColor("#F5E6C8")); btnText.setBackgroundColor(Color.parseColor("#2B2B2B")); isBusy = false
            }, 900)
        }, 500)
    }

    private fun showConcedeEasterEgg() {
        isBusy = true; btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = if (isRu) "лох :)" else "loser :)"; btnText.setTextColor(Color.WHITE); btnText.setBackgroundColor(Color.parseColor("#6F42C1"))
        handler.postDelayed({
            btnText.text = "RECONNECT"; btnText.setTextColor(Color.parseColor("#F5E6C8")); btnText.setBackgroundColor(Color.parseColor("#2B2B2B")); isBusy = false
        }, 3000)
    }

    private val updateCheckRunnable = object : Runnable {
        override fun run() { checkUpdatePushNotification(); handler.postDelayed(this, 6 * 60 * 60 * 1000L) }
    }

    private fun checkUpdatePushNotification() {
        Thread {
            try {
                val localVer = packageManager.getPackageInfo(packageName, 0).versionName ?: return@Thread
                val url = URL("https://github.com")
                val conn = (url.openConnection() as HttpURLConnection).apply { instanceFollowRedirects = true; connectTimeout = 10000; readTimeout = 10000; setRequestProperty("User-Agent", "Mozilla/5.0") }
                conn.responseCode; val finalUrl = conn.url.toString(); conn.disconnect()
    private fun triggerReconnect() {
        isBusy = true; btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = "RESETTING..."; btnText.setTextColor(Color.WHITE); btnText.setBackgroundColor(Color.parseColor("#C95B00"))
        startService(Intent(this, ReconnectVpnService::class.java).setAction("RESET"))
        handler.postDelayed({
            btnText.text = "DONE!"; btnText.setBackgroundColor(Color.parseColor("#1E7E34"))
            handler.postDelayed({
                btnText.text = "RECONNECT"; btnText.setTextColor(Color.parseColor("#F5E6C8")); btnText.setBackgroundColor(Color.parseColor("#2B2B2B")); isBusy = false
            }, 900)
        }, 500)
    }

    private fun showConcedeEasterEgg() {
        isBusy = true; btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        btnText.text = if (isRu) "лох :)" else "loser :)"; btnText.setTextColor(Color.WHITE); btnText.setBackgroundColor(Color.parseColor("#6F42C1"))
        handler.postDelayed({
            btnText.text = "RECONNECT"; btnText.setTextColor(Color.parseColor("#F5E6C8")); btnText.setBackgroundColor(Color.parseColor("#2B2B2B")); isBusy = false
        }, 3000)
    }

    private val updateCheckRunnable = object : Runnable {
        override fun run() { checkUpdatePushNotification(); handler.postDelayed(this, 6 * 60 * 60 * 1000L) }
    }

    private fun checkUpdatePushNotification() {
        Thread {
            try {
                val localVer = packageManager.getPackageInfo(packageName, 0).versionName ?: return@Thread
                val url = URL("https://github.com")
                val conn = (url.openConnection() as HttpURLConnection).apply { instanceFollowRedirects = true; connectTimeout = 10000; readTimeout = 10000; setRequestProperty("User-Agent", "Mozilla/5.0") }
                conn.responseCode; val finalUrl = conn.url.toString(); conn.disconnect()
                val latestTag = finalUrl.substringAfter("/releases/tag/", "").trim('/')
                if (latestTag.isEmpty() || latestTag.removePrefix("v").removePrefix("V") == localVer.trim().removePrefix("v").removePrefix("V")) return@Thread
                val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
                if (prefs.getString("notified_tag", "") == latestTag) return@Thread
                prefs.edit().putString("notified_tag", latestTag).apply()
                showUpdatePush(latestTag)
            } catch (_: Exception) {}
        }.start()
    }

    private fun showUpdatePush(tag: String) {
        val chId = "hs_upd_push_ch"; val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(chId, if (isRu) "Обновления HS Reconnect" else "HS Reconnect Updates", NotificationManager.IMPORTANCE_DEFAULT))
        val openIntent = Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP); putExtra("auto_update_tag", tag) }
        val pi = PendingIntent.getActivity(this, 77, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = Notification.Builder(this, chId).setContentTitle(if (isRu) "Вышло новое обновление ($tag)" else "New update available ($tag)")
            .setContentText(if (isRu) "Нажми, чтобы установить" else "Tap to install now").setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).setContentIntent(pi).build()
        nm.notify(77, notif)
    }

    private fun startForegroundNotif() {
        val chId = "hs_ov_ch"
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(chId, "HS Reconnect", NotificationManager.IMPORTANCE_LOW))
        val pauseIntent = PendingIntent.getService(this, 1, Intent(this, OverlayService::class.java).setAction("TOGGLE_PAUSE"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val restartIntent = PendingIntent.getService(this, 2, Intent(this, OverlayService::class.java).setAction("RESTART_ALL"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopIntent = PendingIntent.getService(this, 3, Intent(this, OverlayService::class.java).setAction("STOP_ALL"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = Notification.Builder(this, chId).setContentTitle("HS Reconnect")
            .setContentText(when { isPaused -> if (isRu) "На паузе" else "Paused"; !ReconnectVpnService.isVpnActive -> if (isRu) "Ожидает отключения стороннего VPN..." else "Waiting for external VPN to turn off..."; else -> if (isRu) "Активен" else "Active" })
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .addAction(Notification.Action.Builder(null, if (isPaused) (if (isRu) "Возобновить" else "Resume") else (if (isRu) "Пауза" else "Pause"), pauseIntent).build())
            .addAction(Notification.Action.Builder(null, if (isRu) "Перезагрузка" else "Restart", restartIntent).build())
            .addAction(Notification.Action.Builder(null, if (isRu) "Выключить" else "Turn Off", stopIntent).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, notif)
    }

    private fun safeUpdateLayout(view: View, lp: WindowManager.LayoutParams) {
        try { if (isRunning && view.isAttachedToWindow) wm.updateViewLayout(view, lp) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy(); isRunning = false; onConcedeDetected = null; handler.removeCallbacksAndMessages(null)
        if (::rootView.isInitialized) try { wm.removeView(rootView) } catch (_: Exception) {}
        if (::vpnDotView.isInitialized) try { wm.removeView(vpnDotView) } catch (_: Exception) {}
    }
}
