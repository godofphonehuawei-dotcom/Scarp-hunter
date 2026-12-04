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
import java.io.File
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

class CaptureService : Service() {
    companion object {
        const val ACTION_SCAN_STATUS = "com.scraphunter.android.SCAN_STATUS"
        const val ACTION_SCAN_ERROR = "com.scraphunter.android.SCAN_ERROR"
    }
    private data class Target(val x: Int, val y: Int, val area: Int)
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
                    val config = loadDetectorConfig()
                    val width = config.optInt("gridWidth", 80).coerceIn(16, 160)
                    val height = config.optInt("gridHeight", 45).coerceIn(16, 90)
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val stepX = maxOf(1, image.width / width)
                    val stepY = maxOf(1, image.height / height)
                    val mask = BooleanArray(width * height)
                    var total = 0L
                    var samples = 0
                    for (gy in 0 until height) for (gx in 0 until width) {
                        val px = minOf(image.width - 1, gx * stepX)
                        val py = minOf(image.height - 1, gy * stepY)
                        val offset = py * rowStride + px * pixelStride
                        if (offset + 2 >= buffer.limit()) continue
                        val red = buffer.get(offset).toInt() and 0xff
                        val green = buffer.get(offset + 1).toInt() and 0xff
                        val blue = buffer.get(offset + 2).toInt() and 0xff
                        val brightness = (red + green + blue) / 3
                        val high = maxOf(red, green, blue)
                        val low = minOf(red, green, blue)
                        val saturation = if (high == 0) 0 else (high - low) * 100 / high
                        total += brightness
                        samples++
                        mask[gy * width + gx] = saturation >= config.optInt("saturationMin", 48) &&
                            brightness in config.optInt("brightnessMin", 35)..config.optInt("brightnessMax", 235)
                    }
                    val target = findTarget(mask, width, height,
                        config.optInt("regionMinArea", 6), config.optInt("regionMaxArea", 700))
                    val average = if (samples > 0) (total / samples).toInt() else 0
                    val frames = frameCount.incrementAndGet()
                    if (frames - lastBroadcast >= 10) {
                        lastBroadcast = frames
                        val candidates = countRegions(mask, width, height,
                            config.optInt("regionMinArea", 6), config.optInt("regionMaxArea", 700))
                        sendBroadcast(Intent(ACTION_SCAN_STATUS).setPackage(packageName)
                            .putExtra("frames", frames).putExtra("brightness", average)
                            .putExtra("candidates", candidates)
                            .putExtra("targetX", target?.x ?: -1)
                            .putExtra("targetY", target?.y ?: -1)
                            .putExtra("targetArea", target?.area ?: 0))
                    }
                } catch (e: Exception) {
                    broadcastError("วิเคราะห์ภาพไม่สำเร็จ: " + (e.message ?: "unknown"))
                } finally { image.close() }
            }, workerHandler)
            display = projection?.createVirtualDisplay("ScrapHunterCapture",
                metrics.widthPixels, metrics.heightPixels, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, workerHandler)
                ?: throw IllegalStateException("สร้างจอเสมือนไม่สำเร็จ")
            sendBroadcast(Intent(ACTION_SCAN_STATUS).setPackage(packageName)
                .putExtra("frames", 0L).putExtra("brightness", 0).putExtra("candidates", 0)
                .putExtra("targetX", -1).putExtra("targetY", -1))
        } catch (e: Exception) { broadcastError(e.message ?: "เกิดข้อผิดพลาด"); stopSelf() }
        return START_NOT_STICKY
    }

    private fun loadDetectorConfig(): JSONObject = try {
        val file = File(filesDir, "detector-config.json")
        if (file.exists()) JSONObject(file.readText()) else JSONObject()
    } catch (_: Exception) { JSONObject() }

    private fun findTarget(mask: BooleanArray, width: Int, height: Int, minArea: Int, maxArea: Int): Target? {
        val seen = BooleanArray(mask.size)
        val queue = ArrayDeque<Int>()
        var best: Target? = null
        var bestScore = Double.MAX_VALUE
        val centerX = (width - 1) / 2.0
        val centerY = (height - 1) / 2.0
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            seen[start] = true
            queue.add(start)
            var area = 0
            var sumX = 0L
            var sumY = 0L
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val x = index % width
                val y = index / width
                area++
                sumX += x
                sumY += y
                val neighbors = intArrayOf(if (x > 0) index - 1 else -1,
                    if (x < width - 1) index + 1 else -1,
                    if (y > 0) index - width else -1,
                    if (y < height - 1) index + width else -1)
                for (next in neighbors) if (next >= 0 && mask[next] && !seen[next]) {
                    seen[next] = true
                    queue.add(next)
                }
            }
            if (area !in minArea..maxArea) continue
            val cx = sumX.toDouble() / area
            val cy = sumY.toDouble() / area
            val score = (cx - centerX) * (cx - centerX) + (cy - centerY) * (cy - centerY)
            if (score < bestScore) {
                bestScore = score
                best = Target((cx * 100 / width).toInt(), (cy * 100 / height).toInt(), area)
            }
        }
        return best
    }

    private fun countRegions(mask: BooleanArray, width: Int, height: Int, minArea: Int, maxArea: Int): Int {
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
                val x = i % width
                val y = i / width
                val neighbors = intArrayOf(if (x > 0) i - 1 else -1,
                    if (x < width - 1) i + 1 else -1,
                    if (y > 0) i - width else -1,
                    if (y < height - 1) i + width else -1)
                for (next in neighbors) if (next >= 0 && mask[next] && !seen[next]) {
                    seen[next] = true
                    queue.add(next)
                }
            }
            if (area in minArea..maxArea) count++
        }
        return count
    }

    private fun broadcastError(reason: String) {
        sendBroadcast(Intent(ACTION_SCAN_ERROR).setPackage(packageName).putExtra("reason", reason))
    }
    private fun createNotification() {
        val channel = "scrap_hunter_capture"
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(channel, "SCRAP HUNTER", NotificationManager.IMPORTANCE_LOW))
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("SCRAP HUNTER")
            .setContentText("กำลังรับและวิเคราะห์ภาพหน้าจอ").build()
        else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("SCRAP HUNTER").build()
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(8, notification,
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(8, notification)
    }
    override fun onDestroy() {
        display?.release()
        reader?.close()
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        worker?.quitSafely()
        super.onDestroy()
    }
}
