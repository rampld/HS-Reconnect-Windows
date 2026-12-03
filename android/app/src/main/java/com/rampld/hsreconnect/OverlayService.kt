package com.rampld.hsreconnect

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.VpnService
import android.os.*
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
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

    private lateinit var vpnDotView: View
    private lateinit var vpnDotParams: WindowManager.LayoutParams
    private var lastDotGreen: Boolean? = null

    private var isLocked = false
    private var isPaused = false
    private var isBusy = false
    private var isDragging = false
    private var uiScale = 1.0f
    private val handler = Handler(Looper.getMainLooper())
    private var waveStep = -3
    private var menuLoadedTime = 0L
    private var serviceStartTime = 0L
    private var lastHsSeenTime = 0L
    private var hasSeenHsInSession = false
    private var lastForegroundPkg = ""

    private val isRu: Boolean
        get() = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "TOGGLE_PAUSE" -> {
                isPaused = !isPaused
                if (isPaused) {
                    rootView.visibility = View.GONE
                    vpnDotView.visibility = View.GONE
                }
                startForegroundNotif()
            }
            "RESTART_ALL" -> {
                isPaused = false
                isBusy = false
                lastForegroundPkg = ""
                menuLoadedTime = 0L
                rootView.visibility = View.GONE
                vpnDotView.visibility = View.GONE
                val vIntent = Intent(this, ReconnectVpnService::class.java).setAction("RESTART")
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(vIntent) else startService(vIntent)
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
        serviceStartTime = System.currentTimeMillis()
        lastHsSeenTime = serviceStartTime
        onConcedeDetected = {
            handler.post {
                val jokeOn = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("concede_joke", true)
                if (jokeOn && !isBusy && rootView.visibility == View.VISIBLE) {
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

            // Круглая кнопка-индикатор статуса VPN справа от значка друзей (левый нижний угол)
            val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 2.5f
            val dotSize = (22 * density).toInt()
            vpnDotView = View(this).apply {
                visibility = View.GONE
            }
            updateVpnDotColor(ReconnectVpnService.isVpnActive)

            vpnDotParams = WindowManager.LayoutParams(
                dotSize,
                dotSize,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }

            if (prefs.contains("dot_x") && prefs.contains("dot_y")) {
                vpnDotParams.x = prefs.getInt("dot_x", 100)
                vpnDotParams.y = prefs.getInt("dot_y", 100)
                clampDotToScreen()
            } else {
                setFriendsRightDotPosition()
            }

            setupDotTouchListener(prefs)

            val scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (isLocked) return false
                    uiScale = (uiScale * detector.scaleFactor).coerceIn(0.6f, 2.5f)
                    applyScale(uiScale)
                    safeUpdateLayout(rootView, params)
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
                            if (moved || kotlin.math.abs(dx) > 14 || kotlin.math.abs(dy) > 14) {
                                moved = true
                                isDragging = true
                                params.x = initX + dx
                                params.y = initY + dy
                                safeUpdateLayout(rootView, params)
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isDragging = false
                        if (moved) {
                            clampToScreen()
                            safeUpdateLayout(rootView, params)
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
            vpnDotView.visibility = View.VISIBLE
            wm.addView(rootView, params)
            wm.addView(vpnDotView, vpnDotParams)

            handler.postDelayed({
                if (!ReconnectVpnService.isHsTrafficActive()) {
                    rootView.visibility = View.GONE
                    vpnDotView.visibility = View.GONE
                }
            }, 1500)
            handler.postDelayed(visibilityCheckRunnable, 1600)
            handler.post(continuousWaveRunnable)
            handler.postDelayed(updateCheckRunnable, 10_000L)
        } catch (e: Exception) {
            Toast.makeText(this, "Overlay error: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun updateVpnDotColor(isGreen: Boolean) {
        if (lastDotGreen == isGreen) return
        lastDotGreen = isGreen
        val density = resources.displayMetrics.density.takeIf { it > 0f } ?: 2.5f
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(if (isGreen) "#00E676" else "#FF1744"))
            setStroke((2 * density).toInt(), Color.parseColor("#FFFFFF"))
        }
        vpnDotView.background = bg
    }

    private fun setFriendsRightDotPosition() {
        val dm = resources.displayMetrics
        val screenW = maxOf(dm.widthPixels, dm.heightPixels)
        val screenH = minOf(dm.widthPixels, dm.heightPixels)
        val density = dm.density.takeIf { it > 0f } ?: 2.5f
        val dotSize = vpnDotParams.width

        vpnDotParams.x = (78 * density).toInt().coerceIn(10, (screenW - dotSize - 10).coerceAtLeast(10))
        vpnDotParams.y = (screenH - dotSize - (18 * density).toInt()).coerceAtLeast(10)
    }

    private fun clampDotToScreen() {
        val dm = resources.displayMetrics
        val screenW = maxOf(dm.widthPixels, dm.heightPixels)
        val screenH = minOf(dm.widthPixels, dm.heightPixels)
        val w = vpnDotParams.width
        val h = vpnDotParams.height
        vpnDotParams.x = vpnDotParams.x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        vpnDotParams.y = vpnDotParams.y.coerceIn(0, (screenH - h).coerceAtLeast(0))
    }

    private fun setupDotTouchListener(prefs: SharedPreferences) {
        var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f
        var moved = false

        vpnDotView.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initX = vpnDotParams.x; initY = vpnDotParams.y
                    touchX = ev.rawX; touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!isLocked) {
                        val dx = (ev.rawX - touchX).toInt()
                        val dy = (ev.rawY - touchY).toInt()
                        if (moved || kotlin.math.abs(dx) > 14 || kotlin.math.abs(dy) > 14) {
                            moved = true
                            vpnDotParams.x = initX + dx
                            vpnDotParams.y = initY + dy
                            safeUpdateLayout(vpnDotView, vpnDotParams)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        clampDotToScreen()
                        safeUpdateLayout(vpnDotView, vpnDotParams)
                        prefs.edit().putInt("dot_x", vpnDotParams.x).putInt("dot_y", vpnDotParams.y).apply()
                    } else if (ev.actionMasked == MotionEvent.ACTION_UP) {
                        onVpnDotClicked()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun animateDotPress() {
        vpnDotView.animate().cancel()
        vpnDotView.animate()
            .scaleX(0.74f)
            .scaleY(0.74f)
            .setDuration(75L)
            .withEndAction {
                vpnDotView.animate()
                    .scaleX(1.10f)
                    .scaleY(1.10f)
                    .setDuration(90L)
                    .withEndAction {
                        vpnDotView.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .setDuration(75L)
                            .start()
                    }
                    .start()
            }
            .start()
    }

    private fun playDuckQuack() {
        Thread {
            var track: AudioTrack? = null
            try {
                val sampleRate = 22050
                val durationSec = 0.36
                val numSamples = (sampleRate * durationSec).toInt()
                val pcm = ShortArray(numSamples)

                var phase = 0.0
                var y1 = 0.0
                var y2 = 0.0
                var z1 = 0.0
                var z2 = 0.0

                for (i in 0 until numSamples) {
                    val t = i.toDouble() / sampleRate
                    // Два слога "кря-кря" (первый покороче 0.0..0.14с, пауза 0.14..0.17с, второй потяжелее 0.17..0.36с)
                    val (localT, sylDur, active) = when {
                        t < 0.14 -> Triple(t, 0.14, true)
                        t < 0.17 -> Triple(0.0, 0.03, false)
                        else -> Triple(t - 0.17, 0.19, true)
                    }

                    if (!active) {
                        pcm[i] = 0
                        continue
                    }

                    val p = (localT / sylDur).coerceIn(0.0, 1.0)
                    // Огибающая слога: резкий удар в начале и быстрый спад в конце
                    val env = when {
                        p < 0.10 -> p / 0.10
                        p < 0.70 -> 1.0 - 0.20 * ((p - 0.10) / 0.60)
                        else -> 0.80 * (1.0 - (p - 0.70) / 0.30)
                    }

                    // Основной тон голосовой связки утки: 320 Гц -> падает до 195 Гц + хрипотца 55 Гц
                    val f0 = (320.0 - 125.0 * p * p) * (1.0 + 0.04 * kotlin.math.sin(2.0 * Math.PI * 55.0 * t))
                    phase += f0 / sampleRate
                    if (phase >= 1.0) phase -= 1.0

                    // Пилообразно-импульсный сигнал (богатый гармониками, как голосовой аппарат утки)
                    val glottal = (2.0 * phase - 1.0) + 0.5 * kotlin.math.sin(2.0 * Math.PI * phase)

                    // Движение "клюва" (формантный резонанс раскрывается вверх до 1250 Гц и закрывается до 650 Гц)
                    val beakOpen = kotlin.math.sin(Math.PI * Math.pow(p, 0.7))
                    val fFormant1 = 620.0 + 680.0 * beakOpen
                    val fFormant2 = 1450.0 + 550.0 * beakOpen

                    // Двухполюсный резонатор 1 (грудной/клювный тембр)
                    val r1 = 0.94
                    val w1 = 2.0 * Math.PI * fFormant1 / sampleRate
                    val out1 = glottal + 2.0 * r1 * kotlin.math.cos(w1) * y1 - r1 * r1 * y2
                    y2 = y1; y1 = out1

                    // Двухполюсный резонатор 2 (носовой призвук "кря")
                    val r2 = 0.92
                    val w2 = 2.0 * Math.PI * fFormant2 / sampleRate
                    val out2 = glottal + 2.0 * r2 * kotlin.math.cos(w2) * z1 - r2 * r2 * z2
                    z2 = z1; z1 = out2

                    val mixed = (out1 * 0.11 + out2 * 0.08) * env
                    val sample = (mixed * 24000.0).toInt().coerceIn(-32767, 32767)
                    pcm[i] = sample.toShort()
                }

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(2)
                    .setSampleRate(sampleRate)
                    .setChannelMask(4)
                    .build()

                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(420)
            } catch (_: Exception) {
            } finally {
                try { track?.stop() } catch (_: Exception) {}
                try { track?.release() } catch (_: Exception) {}
            }
        }.start()
    }

    private var lastDotClickTime = 0L

    private fun onVpnDotClicked() {
        val now = System.currentTimeMillis()
        if (now - lastDotClickTime < 220L) return
        lastDotClickTime = now

        animateDotPress()
        if (lastDotGreen != false) {
            playDuckQuack()
            return
        }

        val prep = try { VpnService.prepare(this) } catch (_: Exception) { null }
        if (prep == null) {
            try {
                val vIntent = Intent(this, ReconnectVpnService::class.java).setAction("START")
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(vIntent) else startService(vIntent)
                Toast.makeText(this, if (isRu) "Сторонний VPN отключён, реконнектор включён!" else "External VPN disconnected, reconnector restored!", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                openVpnSettingsFallback()
            }
        } else {
            openVpnSettingsFallback()
        }
    }

    private fun openVpnSettingsFallback() {
        try {
            val intent = Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Toast.makeText(this, if (isRu) "Отключите сторонний VPN и вернитесь в игру" else "Turn off external VPN and return to game", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            val actIntent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(actIntent)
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
            val glowOn = getSharedPreferences("hs_ov", MODE_PRIVATE).getBoolean("glow_enabled", true)
            if (!isBusy && !isDragging && rootView.visibility == View.VISIBLE) {
                if (glowOn) {
                    renderWaveText(word, waveStep)
                    waveStep++
                    if (waveStep > word.length + 3) waveStep = -3
                } else {
                    btnText.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                    if (btnText.text.toString() != word || btnText.currentTextColor != Color.parseColor("#F5E6C8")) {
                        btnText.text = word
                        btnText.setTextColor(Color.parseColor("#F5E6C8"))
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
                handler.postDelayed(this, 250)
                return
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
                hasSeenHsInSession = true
                lastHsSeenTime = now
            } else if (enabled && vpnOk) {
                // Если игрок закрыл Hearthstone (нет активности игры > 45 сек после игры, или > 3 мин после старта) -> полностью выключаем оверлей и VPN
                val idleTimeout = if (hasSeenHsInSession) 45_000L else 180_000L
                if (now - lastHsSeenTime > idleTimeout) {
                    getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                    try { startService(Intent(this@OverlayService, ReconnectVpnService::class.java).setAction("STOP")) } catch (_: Exception) {}
                    stopSelf()
                    return
                }
            }

            if (inForeground && enabled && !vpnOk) {
                if (vpnDotView.visibility != View.VISIBLE) {
                    clampDotToScreen()
                    safeUpdateLayout(vpnDotView, vpnDotParams)
                    vpnDotView.visibility = View.VISIBLE
                }
                if (rootView.visibility == View.VISIBLE) {
                    rootView.visibility = View.GONE
                }
                handler.postDelayed(this, 250)
                return
            }

            if (inForeground && hsActive && menuReady && vpnOk) {
                if (menuLoadedTime == 0L) menuLoadedTime = System.currentTimeMillis()
                if (System.currentTimeMillis() - menuLoadedTime >= 3000L) {
                    if (rootView.visibility != View.VISIBLE) {
                        clampToScreen()
                        safeUpdateLayout(rootView, params)
                        rootView.visibility = View.VISIBLE
                    }
                    if (vpnDotView.visibility != View.VISIBLE) {
                        clampDotToScreen()
                        safeUpdateLayout(vpnDotView, vpnDotParams)
                        vpnDotView.visibility = View.VISIBLE
                    }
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
            .setContentText(
                when {
                    isPaused -> if (isRu) "На паузе" else "Paused"
                    !ReconnectVpnService.isVpnActive -> if (isRu) "Ожидает отключения стороннего VPN..." else "Waiting for external VPN to turn off..."
                    else -> if (isRu) "Активен" else "Active"
                }
            )
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .addAction(Notification.Action.Builder(null, pauseText, pauseIntent).build())
            .addAction(Notification.Action.Builder(null, restartText, restartIntent).build())
            .addAction(Notification.Action.Builder(null, stopText, stopIntent).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notif)
        }
    }

    private fun safeUpdateLayout(view: View, lp: WindowManager.LayoutParams) {
        try {
            if (isRunning && view.isAttachedToWindow) {
                wm.updateViewLayout(view, lp)
            }
        } catch (_: Exception) {}
    }

    private val updateCheckRunnable = object : Runnable {
        override fun run() {
            checkUpdatePushNotification()
            handler.postDelayed(this, 6 * 60 * 60 * 1000L)
        }
    }

    private fun checkUpdatePushNotification() {
        Thread {
            try {
                val localVer = packageManager.getPackageInfo(packageName, 0).versionName ?: return@Thread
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
                if (latestTag.isEmpty()) return@Thread

                val cleanRemote = latestTag.removePrefix("v").removePrefix("V")
                val cleanLocal = localVer.trim().removePrefix("v").removePrefix("V")
                if (cleanRemote == cleanLocal) return@Thread

                val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
                if (prefs.getString("notified_tag", "") == latestTag) return@Thread
                prefs.edit().putString("notified_tag", latestTag).apply()

                showUpdatePush(latestTag)
            } catch (_: Exception) {}
        }.start()
    }

    private fun showUpdatePush(tag: String) {
        val chId = "hs_upd_push_ch"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            val chName = if (isRu) "Обновления HS Reconnect" else "HS Reconnect Updates"
            val ch = NotificationChannel(chId, chName, NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra("auto_update_tag", tag)
        }
        val pi = PendingIntent.getActivity(
            this, 77, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isRu) "Вышло новое обновление ($tag)" else "New update available ($tag)"
        val text = if (isRu) "Нажми, чтобы установить" else "Tap to install now"

        val notif = Notification.Builder(this, chId)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(77, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        onConcedeDetected = null
        handler.removeCallbacksAndMessages(null)
        if (::rootView.isInitialized) {
            try { wm.removeView(rootView) } catch (_: Exception) {}
        }
        if (::vpnDotView.isInitialized) {
            try { wm.removeView(vpnDotView) } catch (_: Exception) {
    }
}
}
}
