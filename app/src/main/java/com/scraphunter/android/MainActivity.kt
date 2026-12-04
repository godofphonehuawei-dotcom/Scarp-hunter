package com.scraphunter.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val captureRequest = 71
    private lateinit var status: TextView

    private var receiverRegistered = false
    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CaptureService.ACTION_SCAN_STATUS -> {
                    val frames = intent.getLongExtra("frames", 0L)
                    val brightness = intent.getIntExtra("brightness", 0)
                    val candidates = intent.getIntExtra("candidates", 0)
                    status.text = "กำลังสแกนและวิเคราะห์ภาพ\\nรับภาพแล้ว $frames เฟรม\\nจุดภาพต้องตรวจสอบ: $candidates\\nความสว่างเฉลี่ย $brightness/255"
                }
                CaptureService.ACTION_SCAN_ERROR ->
                    status.text = "ระบบสแกนหยุด: " + intent.getStringExtra("reason")
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(CaptureService.ACTION_SCAN_STATUS)
            addAction(CaptureService.ACTION_SCAN_ERROR)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(scanReceiver, filter)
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
        val stop = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                stopService(Intent(this@MainActivity, CaptureService::class.java))
                status.text = "หยุดการจับภาพแล้ว"
            }
        }
        val check = Button(this).apply {
            text = "CHECK FOR UPDATES"
            setOnClickListener { checkForUpdates() }
        }
        val note = TextView(this).apply {
            text = "ตัวตรวจจับรุ่นทดลองใช้สีและพื้นที่ภาพเพื่อหาจุดต้องตรวจสอบ ไม่ใช่ AI ยืนยันว่าเป็นศัตรู และยังไม่สั่งเดินหรือโจมตี"
            textSize = 12f
            setTextColor(0xffaeb8c8.toInt())
            setPadding(0, 24, 0, 0)
            gravity = Gravity.CENTER
        }
        root.addView(title)
        root.addView(status)
        root.addView(start)
        root.addView(stop)
        root.addView(check)
        root.addView(note)
        setContentView(root)
    }

    private fun checkForUpdates() {
        status.text = "กำลังตรวจสอบอัปเดต..."
        thread {
            var connection: HttpURLConnection? = null
            try {
                connection = URL("https://api.github.com/repos/godofphonehuawei-dotcom/Scarp-hunter/releases/latest").openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "SCRAP-HUNTER-Android")
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val release = JSONObject(response)
                val latest = release.optString("tag_name").removePrefix("v")
                val newer = compareVersions(latest, BuildConfig.VERSION_NAME) > 0
                runOnUiThread {
                    status.text = "Version " + BuildConfig.VERSION_NAME
                    if (newer) {
                        val assets = release.optJSONArray("assets")
                        val apkUrl = if (assets == null) "" else {
                            var found = ""
                            for (i in 0 until assets.length()) {
                                val asset = assets.optJSONObject(i)
                                if (asset?.optString("name") == "app-debug.apk") {
                                    found = asset.optString("browser_download_url")
                                    break
                                }
                            }
                            found
                        }
                        if (apkUrl.isBlank()) {
                            AlertDialog.Builder(this).setTitle("พบเวอร์ชันใหม่ $latest")
                                .setMessage("แต่ยังไม่พบไฟล์ APK สำหรับติดตั้ง ลองใหม่ภายหลัง")
                                .setPositiveButton("เปิดหน้า Release") { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.optString("html_url"))))
                                }.setNegativeButton("ปิด", null).show()
                        } else {
                            AlertDialog.Builder(this)
                                .setTitle("มีอัปเดต SCRAP HUNTER!")
                                .setMessage("เวอร์ชันใหม่: $latest\n\nกดดาวน์โหลด APK แล้วเปิดไฟล์ที่ดาวน์โหลดเพื่อติดตั้ง")
                                .setPositiveButton("ดาวน์โหลดอัปเดต") { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
                                }
                                .setNeutralButton("รายละเอียด") { _, _ ->
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.optString("html_url"))))
                                }
                                .setNegativeButton("ไว้ก่อน", null)
                                .show()
                        }
                    } else {
                        AlertDialog.Builder(this).setMessage("ใช้เวอร์ชันล่าสุดแล้ว")
                            .setPositiveButton("ตกลง", null).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Version " + BuildConfig.VERSION_NAME
                    AlertDialog.Builder(this).setMessage("ตรวจสอบอัปเดตไม่ได้: " + (e.message ?: "network error"))
                        .setPositiveButton("ตกลง", null).show()
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val left = a.split(".").map { it.toIntOrNull() ?: 0 }
        val right = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    @Deprecated("Deprecated by Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == RESULT_OK && data != null) {
            try {
                val service = Intent(this, CaptureService::class.java)
                    .putExtra("resultCode", resultCode).putExtra("captureData", data)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
                status.text = "ได้รับอนุญาตแล้ว กำลังเริ่มสแกน..."
            } catch (e: Exception) {
                status.text = "เริ่มจับภาพไม่ได้: " + (e.message ?: "unknown error")
            }
        }
    }
}
