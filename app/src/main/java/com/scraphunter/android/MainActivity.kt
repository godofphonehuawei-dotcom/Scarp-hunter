package com.scraphunter.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crashFile = java.io.File(filesDir, "last_crash.txt")
        if (crashFile.exists()) {
            val report = crashFile.readText()
            val reportView = TextView(this).apply {
                text = "SCRAP HUNTER DIAGNOSTICS\\n\\nแอปเคยปิดตัวเพราะข้อผิดพลาดนี้:\\n\\n" + report
                textSize = 12f
                setTextColor(0xffeeeeee.toInt())
                setPadding(20, 24, 20, 24)
            }
            setContentView(android.widget.ScrollView(this).apply { addView(reportView) })
            crashFile.delete()
            return
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 24)
            setBackgroundColor(0xff10131b.toInt())
        }
        val title = TextView(this).apply {
            text = "SCRAP HUNTER"; textSize = 28f
            setTextColor(0xffffffff.toInt()); gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "Version " + BuildConfig.VERSION_NAME + "\nพร้อมใช้งาน"
            textSize = 16f; setTextColor(0xffd7deea.toInt()); setPadding(0, 28, 0, 28)
        }
        val start = Button(this).apply {
            text = "START SCREEN SCAN"
            setOnClickListener {
                val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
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
            setOnClickListener { checkForUpdates(true) }
        }
        val note = TextView(this).apply {
            text = "รุ่นต้นแบบ: ยังไม่มีระบบเดินหรือโจมตีอัตโนมัติ"
            textSize = 12f; setTextColor(0xffaeb8c8.toInt()); setPadding(0, 24, 0, 0)
        }
        root.addView(title); root.addView(status); root.addView(start); root.addView(stop)
        root.addView(check); root.addView(note)
        setContentView(root)
        checkForUpdates(false)
    }

    private fun checkForUpdates(showCurrent: Boolean) {
        status.text = "กำลังตรวจสอบอัปเดต..."
        thread {
            try {
                val connection = (URL("https://api.github.com/repos/godofphonehuawei-dotcom/Scarp-hunter/releases/latest").openConnection() as HttpURLConnection)
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "SCRAP-HUNTER-Android")
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val release = JSONObject(response)
                val latest = release.optString("tag_name").removePrefix("v")
                val url = release.optString("html_url")
                val notes = release.optString("body", "มีการปรับปรุงความเสถียร")
                val newer = compareVersions(latest, BuildConfig.VERSION_NAME) > 0
                runOnUiThread {
                    status.text = "Version " + BuildConfig.VERSION_NAME + if (newer) " • มีอัปเดตใหม่" else " • เป็นเวอร์ชันล่าสุด"
                    if (newer) {
                        AlertDialog.Builder(this)
                            .setTitle("มีอัปเดต SCRAP HUNTER!")
                            .setMessage("เวอร์ชันใหม่: $latest\n\n$notes\n\nกดอัปเดตเพื่อดาวน์โหลด APK เวอร์ชันใหม่")
                            .setPositiveButton("อัปเดต") { _, _ ->
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                            .setNegativeButton("ไว้ก่อน", null)
                            .show()
                    } else if (showCurrent) {
                        AlertDialog.Builder(this).setTitle("เป็นเวอร์ชันล่าสุดแล้ว")
                            .setMessage("SCRAP HUNTER เวอร์ชัน " + BuildConfig.VERSION_NAME)
                            .setPositiveButton("ตกลง", null).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    status.text = "Version " + BuildConfig.VERSION_NAME + " • ตรวจสอบอัปเดตไม่ได้"
                    if (showCurrent) AlertDialog.Builder(this)
                        .setMessage("เชื่อมต่อ GitHub ไม่สำเร็จ ลองใหม่ภายหลัง")
                        .setPositiveButton("ตกลง", null).show()
                }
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
            val service = Intent(this, CaptureService::class.java)
                .putExtra("resultCode", resultCode).putExtra("captureData", data)
            startForegroundService(service)
            status.text = "กำลังจับภาพหน้าจอ — กด STOP เพื่อหยุด"
        }
    }
}