package com.scraphunter.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class GameControlAccessibilityService : AccessibilityService() {
    companion object {
        const val ACTION_FARM_START = "com.scraphunter.android.FARM_START"
        const val ACTION_FARM_STOP = "com.scraphunter.android.FARM_STOP"
        const val ACTION_FARM_STATUS = "com.scraphunter.android.FARM_STATUS"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var targetX = -1
    private var targetY = -1
    private var lastHammer = 0L
    private var lastRocket = 0L
    private var lastBoost = 0L
    private var lastSwing = 0L
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CaptureService.ACTION_SCAN_STATUS -> {
                    targetX = intent.getIntExtra("targetX", -1)
                    targetY = intent.getIntExtra("targetY", -1)
                }
                ACTION_FARM_START -> {
                    if (!running) {
                        running = true
                        broadcastStatus("เริ่มควบคุมเกมแล้ว")
                        handler.post(controlLoop)
                    }
                }
                ACTION_FARM_STOP -> {
                    running = false
                    handler.removeCallbacks(controlLoop)
                    broadcastStatus("หยุดควบคุมเกมแล้ว")
                }
            }
        }
    }

    private val controlLoop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            if (targetX >= 0 && targetY >= 0) {
                moveTowardTarget()
                if (now - lastSwing >= 1500) {
                    tap(0.93f, 0.84f)
                    lastSwing = now
                }
                if (now - lastHammer >= 5000) {
                    tap(0.70f, 0.58f)
                    lastHammer = now
                }
                if (now - lastRocket >= 8000) {
                    tap(0.68f, 0.75f)
                    lastRocket = now
                }
                if (now - lastBoost >= 10000) {
                    tap(0.71f, 0.90f)
                    lastBoost = now
                }
                broadcastStatus("กำลังเข้าหาเป้าหมายและใช้สกิล")
            } else {
                broadcastStatus("กำลังค้นหาเป้าหมาย — ยังไม่กดสกิล")
            }
            handler.postDelayed(this, 1100)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val filter = IntentFilter().apply {
            addAction(CaptureService.ACTION_SCAN_STATUS)
            addAction(ACTION_FARM_START)
            addAction(ACTION_FARM_STOP)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
        broadcastStatus("พร้อมควบคุมเกม")
    }

    private fun screenSize(): Pair<Float, Float> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        return Pair(metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())
    }

    private fun moveTowardTarget() {
        val (w, h) = screenSize()
        // Joystick center/radius are proportional to the supplied 1536x691 game screenshot.
        val startX = w * 0.134f
        val startY = h * 0.842f
        val dx = (targetX / 100f - 0.47f).coerceIn(-1f, 1f)
        val dy = (targetY / 100f - 0.60f).coerceIn(-1f, 1f)
        val length = max(0.01f, kotlin.math.sqrt(dx * dx + dy * dy))
        val endX = startX + (dx / length) * w * 0.043f
        val endY = startY + (dy / length) * h * 0.095f
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 850))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun tap(xRatio: Float, yRatio: Float) {
        val (w, h) = screenSize()
        val x = w * xRatio
        val y = h * yRatio
        val path = Path().apply { moveTo(x, y); lineTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun broadcastStatus(message: String) {
        sendBroadcast(Intent(ACTION_FARM_STATUS).setPackage(packageName).putExtra("status", message))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {
        running = false
        handler.removeCallbacks(controlLoop)
        broadcastStatus("ระบบควบคุมถูกขัดจังหวะ")
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(controlLoop)
        if (receiverRegistered) unregisterReceiver(receiver)
        super.onDestroy()
    }
}