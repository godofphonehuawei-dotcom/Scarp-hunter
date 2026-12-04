package com.scraphunter.android

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val captureRequest = 71
    private val overlayRequest = 72\n    private val farmStatusReceiver = object : BroadcastReceiver() {\n        override fun onReceive(context: Context?, intent: Intent?) {\n            status.text = intent?.getStringExtra("status") ?: "สถานะควบคุมไม่ทราบ"\n        }\n    }\n    private var farmReceiverRegistered = false
    private lateinit var status: TextView
    private var receiverRegistered = false

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CaptureService.ACTION_SCAN_STATUS -> {
                    val frames = intent.getLongExtra("frames", 0L)
                    val brightness = intent.getIntExtra("brightness", 0)
                    val candidates = intent.getIntExtra("candidates", 0)
                    val x = intent.getIntExtra("targetX", -1)
                    val y = intent.getIntExtra("targetY", -1)
                    val target = if (x >= 0 && y >= 0) "เป้าหมายต้องสงสัย: ($x%, $y%)" else "ยังไม่พบเป้าหมาย"
                    status.text = "กำลังสแกนและวิเคราะห์ภาพ\nรับภาพแล้ว $frames เฟรม\nจุดต้องสงสัย: $candidates\n$target\nความสว่างเฉลี่ย $brightness/255"
                }
                CaptureService.ACTION_SCAN_ERROR -> status.text =
                    "ระบบสแกนหยุด: " + (intent.getStringExtra("reason") ?: "unknown")
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(CaptureService.ACTION_SCAN_STATUS)
            addAction(CaptureService.ACTION_SCAN_ERROR)\n            addAction(GameControlAccessibilityService.ACTION_FARM_STATUS)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(scanReceiver, filter)
        }
        receiverRegistered = true
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(scanReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 24)
            setBackgroundColor(0xff10131b.toInt())
        }
        val title = TextView(this).apply {
            text = "SCRAP HUNTER"
            textSize = 28f
            setTextColor(0xffffffff.toInt())
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "Version " + BuildConfig.VERSION_NAME + "\nพร้อมใช้งาน"
            textSize = 16f
            setTextColor(0xffd7deea.toInt())
            setPadding(0, 28, 0, 28)
            gravity = Gravity.CENTER
        }
        val start = Button(this).apply {
            text = "START SCREEN SCAN"
            setOnClickListener {
                try {
                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
                } catch (e: Exception) {
                    status.text = "เปิดระบบจับภาพไม่ได้: " + (e.message ?: "unknown error")
                }
            }
        }
        val hudButton = Button(this).apply {
            text = "ENABLE FLOATING HUD"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@MainActivity)) {
                    startService(Intent(this@MainActivity, HudOverlayService::class.java))
                    status.text = "เปิด HUD ลอยแล้ว"
                } else {
                    status.text = "อนุญาตให้แสดงทับแอปอื่นเพื่อใช้ HUD"
                    startActivityForResult(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                        overlayRequest
                    )
                }
            }
        }
        val enableControl = Button(this).apply {\n            text = "ENABLE GAME CONTROL"\n            setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }\n        }\n        val startFarm = Button(this).apply {\n            text = "START AUTO FARM"\n            setOnClickListener { sendBroadcast(Intent(GameControlAccessibilityService.ACTION_FARM_START).setPackage(packageName)) }\n        }\n        val stop = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                sendBroadcast(Intent(GameControlAccessibilityService.ACTION_FARM_STOP).setPackage(packageName))\n                stopService(Intent(this@MainActivity, CaptureService::class.java))
                stopService(Intent(this@MainActivity, HudOverlayService::class.java))
                status.text = "หยุดการสแกนและ HUD แล้ว"
            }
        }
        val check = Button(this).apply {
            text = "CHECK FOR UPDATES"
            setOnClickListener { checkForUpdates() }
        }
        val note = TextView(this).apply {
            text = "อัปเดตชุดข้อมูลได้ในแอป ส่วนโค้ด Android ต้องติดตั้ง APK รุ่นใหม่"
            textSize = 12f
            setTextColor(0xffaeb8c8.toInt())
            setPadding(0, 24, 0, 0)
            gravity = Gravity.CENTER
        }
        root.addView(title)
        root.addView(status)
        root.addView(start)
        root.addView(hudButton)
        root.addView(stop)
        root.addView(check)
        root.addView(note)
        setContentView(root)
    }

    private fun checkForUpdates() {
        status.text = "กำลังตรวจสอบชุดข้อมูลอัปเดต..."
        thread {
            var connection: HttpURLConnection? = null
            try {
                val manifestUrl = "https://raw.githubusercontent.com/godofphonehuawei-dotcom/Scarp-hunter/main/updates/manifest.json"
                connection = URL(manifestUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Cache-Control", "no-cache")
                val manifestJson = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                connection.disconnect()
                connection = null
                val remoteVersion = manifestJson.optInt("dataVersion", 0)
                val localVersion = getSharedPreferences("updates", MODE_PRIVATE).getInt("dataVersion", 0)
                if (remoteVersion <= localVersion) {
                    runOnUiThread { status.text = "Version " + BuildConfig.VERSION_NAME + "\nชุดข้อมูลล่าสุดแล้ว (รุ่น $localVersion)" }
                    return@thread
                }
                val path = manifestJson.getString("configPath")
                require(path == "updates/detector-config.json") { "เส้นทางชุดข้อมูลไม่ถูกต้อง" }
                connection = URL("https://raw.githubusercontent.com/godofphonehuawei-dotcom/Scarp-hunter/main/$path").openConnection() as HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Cache-Control", "no-cache")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                connection = null
                val config = JSONObject(body)
                require(config.optInt("configVersion", -1) == remoteVersion) { "เวอร์ชันชุดข้อมูลไม่ตรงกับ manifest" }
                require(config.optInt("gridWidth") in 16..160 && config.optInt("gridHeight") in 16..90) { "ขนาดกริดไม่ถูกต้อง" }
                require(config.optInt("saturationMin") in 0..100) { "ค่า saturation ไม่ถูกต้อง" }
                require(config.optInt("brightnessMin") in 0..255 && config.optInt("brightnessMax") in 0..255) { "ค่าความสว่างไม่ถูกต้อง" }
                val target = File(filesDir, "detector-config.json")
                val temp = File(filesDir, "detector-config.tmp")
                temp.writeText(body)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                getSharedPreferences("updates", MODE_PRIVATE).edit().putInt("dataVersion", remoteVersion).apply()
                runOnUiThread {
                    status.text = "อัปเดตชุดข้อมูลแล้ว รุ่น $remoteVersion"
                    AlertDialog.Builder(this).setTitle("อัปเดตสำเร็จ")
                        .setMessage("ดาวน์โหลดเฉพาะไฟล์ตั้งค่าที่เปลี่ยนแล้ว ไม่ต้องเปิด Chrome หรือโหลด APK")
                        .setPositiveButton("ตกลง", null).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "อัปเดตไม่สำเร็จ: " + (e.message ?: "network error")
                    AlertDialog.Builder(this).setMessage("อัปเดตชุดข้อมูลไม่ได้: " + (e.message ?: "network error"))
                        .setPositiveButton("ตกลง", null).show()
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    @Deprecated("Deprecated by Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == overlayRequest) {
            if (Settings.canDrawOverlays(this)) {
                startService(Intent(this, HudOverlayService::class.java))
                status.text = "เปิด HUD ลอยแล้ว"
            }
            return
        }
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            try {
                val service = Intent(this, CaptureService::class.java)
                    .putExtra("resultCode", resultCode)
                    .putExtra("captureData", data)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
                status.text = "ได้รับอนุญาตแล้ว กำลังเริ่มสแกน..."
            } catch (e: Exception) {
                status.text = "เริ่มจับภาพไม่ได้: " + (e.message ?: "unknown error")
            }
        }
    }
}
