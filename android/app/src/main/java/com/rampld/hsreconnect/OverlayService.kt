package com.rampld.hsreconnect

import android.app.*
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.*
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var rootView: LinearLayout
    private lateinit var btnText: TextView
    private lateinit var lockBtn: TextView
    private var isLocked = false
    private var isBusy = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotif()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences("hs_ov", MODE_PRIVATE)
        isLocked = prefs.getBoolean("locked", false)

        rootView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#E01E1E1E"))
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
    }

    private fun triggerReconnect() {
        isBusy = true
        btnText.text = "RESETTING..."
        btnText.setBackgroundColor(Color.parseColor("#C95B00"))
        startService(Intent(this, ReconnectVpnService::class.java).setAction("RESET"))
        handler.postDelayed({
            btnText.text = "DONE!"
            btnText.setBackgroundColor(Color.parseColor("#1E7E34"))
            handler.postDelayed({
                btnText.text = "RECONNECT"
                btnText.setBackgroundColor(Color.parseColor("#2B2B2B"))
                isBusy = false
            }, 1000)
        }, 700)
    }

    private fun startForegroundNotif() {
        val chId = "hs_ov_ch"
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(chId, "HS Reconnect", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val notif = Notification.Builder(this, chId)
            .setContentTitle("HS Reconnect")
            .setContentText("Оверлей активен")
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .build()
        startForeground(1, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::rootView.isInitialized) wm.removeView(rootView)
    }
}
