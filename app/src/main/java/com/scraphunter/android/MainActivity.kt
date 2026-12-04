package com.scraphunter.android
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private val captureRequest = 71
    private lateinit var status: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = "Prototype v0.1.0\nกด START แล้วอนุญาตจับภาพหน้าจอ"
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
        val note = TextView(this).apply {
            text = "รุ่นนี้เป็นฐานทดสอบการจับภาพหน้าจอ ยังไม่สั่งเดินหรือโจมตีอัตโนมัติ เพราะต้องปรับเทียบตำแหน่งศัตรูและปุ่มบนเครื่องจริงก่อน"
            textSize = 12f; setTextColor(0xffaeb8c8.toInt()); setPadding(0, 24, 0, 0)
        }
        root.addView(title); root.addView(status); root.addView(start); root.addView(stop); root.addView(note)
        setContentView(root)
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
