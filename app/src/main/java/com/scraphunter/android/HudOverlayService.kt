package com.scraphunter.android

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

class HudOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var hud: TextView? = null
    private var registered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CaptureService.ACTION_SCAN_STATUS -> {
                    val frames = intent.getLongExtra("frames", 0L)
                    val candidates = intent.getIntExtra("candidates", 0)
                    val x = intent.getIntExtra("targetX", -1)
                    val y = intent.getIntExtra("targetY", -1)
                    val target = if (x >= 0 && y >= 0) "เป้าหมาย: ($x%, $y%)" else "เป้าหมาย: ยังไม่พบ"
                    hud?.text = "SCRAP HUNTER\nสแกน: ทำงาน\nจุดต้องสงสัย: $candidates\n$target\nเฟรม: $frames"
                }
                CaptureService.ACTION_SCAN_ERROR -> hud?.text =
                    "SCRAP HUNTER\nสแกนหยุด: " + (intent.getStringExtra("reason") ?: "unknown")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        hud = TextView(this).apply {
            text = "SCRAP HUNTER\nHUD พร้อมใช้งาน"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(18, 14, 18, 14)
            background = GradientDrawable().apply {
                setColor(0xdd101722.toInt())
                cornerRadius = 18f
                setStroke(2, 0xff42d7a3.toInt())
            }
        }
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 16
            y = 120
        }
        windowManager?.addView(hud, params)
        val filter = IntentFilter().apply {
            addAction(CaptureService.ACTION_SCAN_STATUS)
            addAction(CaptureService.ACTION_SCAN_ERROR)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        registered = true
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (registered) unregisterReceiver(receiver)
        if (hud != null) windowManager?.removeView(hud)
        hud = null
        super.onDestroy()
    }
}
