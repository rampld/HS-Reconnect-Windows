package com.rampld.hsreconnect

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            text = "HS Reconnect"
            textSize = 26f
            setTextColor(Color.parseColor("#F5E6C8"))
            gravity = Gravity.CENTER
        }

        val hint = TextView(this).apply {
            text = "1. Разрешите показ поверх окон\n2. Подтвердите локальный VPN\n3. Запустите Hearthstone"
            textSize = 15f
            setTextColor(Color.parseColor("#CCCCCC"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 48)
        }

        val startBtn = Button(this).apply {
            text = "ЗАПУСТИТЬ ОВЕРЛЕЙ"
            textSize = 16f
            setBackgroundColor(Color.parseColor("#C95B00"))
            setTextColor(Color.WHITE)
            setPadding(40, 24, 40, 24)
            setOnClickListener { checkPermissionsAndStart() }
        }

        val stopBtn = Button(this).apply {
            text = "ОСТАНОВИТЬ"
            textSize = 14f
            setBackgroundColor(Color.parseColor("#333333"))
            setTextColor(Color.LTGRAY)
            setPadding(32, 18, 32, 18)
            setOnClickListener {
                getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                startService(Intent(this@MainActivity, ReconnectVpnService::class.java).setAction("STOP"))
            }
        }

        root.addView(title)
        root.addView(hint)
        root.addView(startBtn)
        val space = TextView(this).apply { height = 24 }
        root.addView(space)
        root.addView(stopBtn)
        setContentView(root)
    }

    private fun checkPermissionsAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivityForResult(intent, 102)
            return
        }
        val vpnIntent = VpnService.prepare(this)
        if (vpnIntent != null) {
            startActivityForResult(vpnIntent, 103)
        } else {
            launchServices()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 102 || requestCode == 103) {
            checkPermissionsAndStart()
        }
    }

    private fun launchServices() {
        getSharedPreferences("hs_ov", MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
        startService(Intent(this, ReconnectVpnService::class.java).setAction("START"))
        val ov = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(ov) else startService(ov)
        moveTaskToBack(true)
    }
}
