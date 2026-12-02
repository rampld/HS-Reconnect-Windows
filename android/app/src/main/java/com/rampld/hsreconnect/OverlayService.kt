package com.rampld.hsreconnect

import android.app.*
import android.app.usage.UsageStatsManager
import android.content.*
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
import java.util.Locale

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var btnText: TextView
    private lateinit var lockBtn: TextView
    private var isLocked = false
    private var isBusy = false
    private val handler = Handler(Looper.getMainLooper())
    private var waveStep = -3
    private var menuLoadedTime = 0L

    private val isRu: Boolean
        get() = Locale.getDefault().language.lowercase() in listOf("ru", "uk", "be", "kk")

    private val concedeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "com.rampld.hsreconnect.CONCEDE_DETECTED" && !isBusy) {
                showConcedeEasterEgg()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotif()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val filter = IntentFilter("com.rampld.hsreconnect.CONCEDE_DETECTED")
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(concedeReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(concedeReceiver, filter)

        val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
        isLocked = prefs.getBoolean("locked", false)

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#E01E1E1E"))
            visibility = View.GONE
        }

        btnText = TextView(this).apply {
            text = "RECONNECT"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F5E6C8"))
            setBackgroundColor(Color.parseColor("#2B2B2B"))
            setPadding(26, 14, 26, 14)
        }

        lockBtn = TextView(this).apply {
            text = if (isLocked) "🔒" else "🔓"
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor(if (isLocked) "#1E7E34" else "#C95B00"))
            setPadding(16, 14, 16, 14)
            setOnClickListener {
                isLocked = !isLocked
                text = if (isLocked) "🔒" else "🔓"
                setBackgroundColor(Color.parseColor(if (isLocked) "#1E7E34" else "#C95B00"))
                prefs.edit().putBoolean("locked", isLocked).apply()
            }
        }

        rootView.addView(btnText)
        rootView.addView(lockBtn)

        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 120)
            y = prefs.getInt("y", 120)
        }

        var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f; var moved = false
        btnText.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    touchX = ev.rawX; touchY = ev.rawY; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (!isLocked && (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6)) {
                        moved = true
                        params.x = initX + dx; params.y = initY + dy
                        wm.updateViewLayout(rootView, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.edit().putInt("x", params.x).putInt("y", params.y).apply()
                    } else if (!isBusy) {
                        triggerReconnect()
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(rootView, params)
        handler.post(visibilityCheckRunnable)
        handler.post(continuousWaveRunnable)
    }
    private fun renderWaveText(word: String, step: Int) {
        val span = SpannableString(word)
        val baseColor = Color.parseColor("#F5E6C8")
        val glowColors = intArrayOf(
            Color.parseColor("#FFE89E"),
            Color.parseColor("#FFF8DC"),
            Color.parseColor("#FFFFFF"),
            Color.parseColor("#FFF8DC"),
            Color.parseColor("#FFE89E")
        )
        for (i in word.indices) {
            val dist = kotlin.math.abs(i - step)
            val color = if (dist < glowColors.size) glowColors[dist] else baseColor
            span.setSpan(ForegroundColorSpan(color), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        btnText.text = span
    }

    private val continuousWaveRunnable = object : Runnable {
        override fun run() {
            val word = "RECONNECT"
            if (!isBusy && rootView.visibility == View.VISIBLE) {
                renderWaveText(word, waveStep)
                waveStep++
                if (waveStep > word.length + 3) waveStep = -3
            }
            handler.postDelayed(this, 65)
        }
    }

    private val visibilityCheckRunnable = object : Runnable {
        override fun run() {
            val hsActive = isHearthstoneForeground()
            val menuReady = ReconnectVpnService.isMenuReady
            if (hsActive && menuReady) {
                if (menuLoadedTime == 0L) menuLoadedTime = System.currentTimeMillis()
                if (System.currentTimeMillis() - menuLoadedTime >= 3500L) {
                    if (rootView.visibility != View.VISIBLE) rootView.visibility = View.VISIBLE
                }
            } else {
                if (!hsActive) menuLoadedTime = 0L
                if (rootView.visibility == View.VISIBLE) rootView.visibility = View.GONE
            }
            handler.postDelayed(this, 400)
        }
    }

    private fun isHearthstoneForeground(): Boolean {
        val usm = getSystemService(USAGE_STATS_SERVICE) as? UsageStatsManager ?: return ReconnectVpnService.isHsTrafficActive()
        val now = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 10_000, now)
        if (!stats.isNullOrEmpty()) {
            val top = stats.maxByOrNull { it.lastTimeUsed }
            if (top != null) return top.packageName == "com.blizzard.wtcg.hearthstone"
        }
        return ReconnectVpnService.isHsTrafficActive()
    }

    private fun triggerReconnect() {
        isBusy = true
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
    val notif = Notification.Builder(this, chId)
            .setContentTitle("HS Reconnect")
            .setContentText("Overlay active")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

        startForeground(1, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(concedeReceiver) } catch (_: Exception) {}
        handler.removeCallbacksAndMessages(null)
        if (::rootView.isInitialized) wm.removeView(rootView)
    }
}
