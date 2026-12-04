package com.scraphunter.android

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File\nimport org.json.JSONObject\nimport java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

class CaptureService : Service() {
    companion object {
        const val ACTION_SCAN_STATUS = "com.scraphunter.android.SCAN_STATUS"
        const val ACTION_SCAN_ERROR = "com.scraphunter.android.SCAN_ERROR"
    }
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val frameCount = AtomicLong(0)
    private var lastBroadcast = 0L
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { broadcastError("ระบบจับภาพถูกหยุด"); stopSelf() }
    }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotification()
        try {
            val result = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED)
                ?: throw IllegalArgumentException("ไม่มีผลการอนุญาต")
            @Suppress("DEPRECATION")
            val data = intent.getParcelableExtra<Intent>("captureData")
                ?: throw IllegalArgumentException("ไม่มีข้อมูลการอนุญาต")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(result, data)
                ?: throw IllegalStateException("สร้าง MediaProjection ไม่สำเร็จ")
            projection?.registerCallback(projectionCallback, Handler(mainLooper))
            worker = HandlerThread("ScrapHunterFrameReader").also { it.start() }
            workerHandler = Handler(worker!!.looper)
            reader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 3)
            reader?.setOnImageAvailableListener({ source ->
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val stepX = maxOf(1, image.width / 80)
                    val stepY = maxOf(1, image.height / 45)
                    var total = 0L
                    var samples = 0
                    val mask = BooleanArray(80 * 45)
                    for (gy in 0 until 45) for (gx in 0 until 80) {
                        val x = minOf(image.width - 1, gx * stepX)
                        val y = minOf(image.height - 1, gy * stepY)
                        val offset = y * rowStride + x * pixelStride
                        if (offset + 2 >= buffer.limit()) continue
                        val r = buffer.get(offset).toInt() and 0xff
                        val g = buffer.get(offset + 1).toInt() and 0xff
                        val b = buffer.get(offset + 2).toInt() and 0xff
                        total += (r + g + b) / 3
                        samples++
                        val hi = maxOf(r, g, b)
                        val lo = minOf(r, g, b)
                        val lum = (r + g + b) / 3
                        val saturation = if (hi == 0) 0 else (hi - lo) * 100 / hi
                        // Color/area heuristic: candidate regions, not confirmed enemies.
                        mask[gy * 80 + gx] = saturation >= 48 && lum in 35..235
                    }
                    val brightness = if (samples > 0) (total / samples).toInt() else 0
                    val candidates = countRegions(mask, gridW, gridH, cfg.optInt("regionMinArea", 6), cfg.optInt("regionMaxArea", 700))
                    val frames = frameCount.incrementAndGet()
                    if (frames - lastBroadcast >= 10) {
                        lastBroadcast = frames
                        sendBroadcast(Intent(ACTION_SCAN_STATUS).setPackage(packageName)
                            .putExtra("frames", frames).putExtra("brightness", brightness)
                            .putExtra("candidates", candidates))
                    }
                } catch (e: Exception) {
                    broadcastError("วิเคราะห์ภาพไม่สำเร็จ: " + (e.message ?: "unknown"))
                } finally { image.close() }
            }, workerHandler)
            display = projection?.createVirtualDisplay(
                "ScrapHunterCapture", metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, workerHandler
            ) ?: throw IllegalStateException("สร้างจอเสมือนไม่สำเร็จ")
            sendBroadcast(Intent(ACTION_SCAN_STATUS).setPackage(packageName)
                .putExtra("frames", 0L).putExtra("brightness", 0).putExtra("candidates", 0))
        } catch (e: Exception) {
            broadcastError(e.message ?: "เกิดข้อผิดพลาด"); stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun loadDetectorConfig(): JSONObject {\n        return try {\n            val file = File(filesDir, "detector-config.json")\n            if (file.exists()) JSONObject(file.readText()) else JSONObject()\n        } catch (_: Exception) { JSONObject() }\n    }\n\n    private fun countRegions(mask: BooleanArray, width: Int, height: Int, minArea: Int, maxArea: Int): Int {
        val seen = BooleanArray(mask.size)
        val queue = ArrayDeque<Int>()
        var count = 0
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            seen[start] = true
            queue.add(start)
            var area = 0
            while (queue.isNotEmpty()) {
                val i = queue.removeFirst()
                area++
                val x = i % 80
                val y = i / 80
                val n = intArrayOf(if (x > 0) i - 1 else -1, if (x < 79) i + 1 else -1,
                    if (y > 0) i - 80 else -1, if (y < 44) i + 80 else -1)
                for (j in n) if (j >= 0 && mask[j] && !seen[j]) { seen[j] = true; queue.add(j) }
            }
            if (area in minArea..maxArea) count++
        }
        return count
    }

    private fun broadcastError(reason: String) {
        sendBroadcast(Intent(ACTION_SCAN_ERROR).setPackage(packageName).putExtra("reason", reason))
    }
    private fun createNotification() {
        val id = "scrap_hunter_capture"
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(id, "SCRAP HUNTER", NotificationManager.IMPORTANCE_LOW))
        val n = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, id)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("SCRAP HUNTER")
            .setContentText("กำลังรับและวิเคราะห์ภาพหน้าจอ").build()
        else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("SCRAP HUNTER").build()
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(8, n,
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(8, n)
    }
    override fun onDestroy() {
        display?.release(); reader?.close()
        projection?.unregisterCallback(projectionCallback); projection?.stop()
        worker?.quitSafely(); super.onDestroy()
    }
}
