package com.hpnguyen.fps

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var power: Switch
    private var sync = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("fps", MODE_PRIVATE)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        fun label(t: String) = TextView(this).apply {
            text = t; textSize = 15f; setPadding(0, dp(18), 0, dp(4))
        }
        fun seek(key: String, min: Int, max: Int, def: Int) = SeekBar(this).apply {
            this.max = max - min
            progress = prefs.getInt(key, def) - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) prefs.edit().putInt(key, min + p).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        col.addView(TextView(this).apply { text = "HP Nguyên · FPS Meter"; textSize = 22f })

        col.addView(Button(this).apply {
            text = "1. Cấp quyền hiển thị trên ứng dụng khác"
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            }
        })

        power = Switch(this).apply {
            text = "2. Hiện đo FPS"
            textSize = 16f
            setOnCheckedChangeListener { _, on -> if (!sync) toggle(on) }
        }
        col.addView(power)

        col.addView(Switch(this).apply {
            text = "Khoá vị trí (chạm xuyên qua, không cản game)"
            isChecked = prefs.getBoolean("locked", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("locked", on).apply() }
        })
        col.addView(TextView(this).apply {
            text = "Tắt khoá để kéo chữ FPS tới bất kỳ đâu. Khi đang trong game, bấm nút \"Khoá/Mở khoá\" ở thanh thông báo."
            textSize = 12f
        })

        col.addView(Switch(this).apply {
            text = "Dùng root để đo FPS game thật"
            isChecked = prefs.getBoolean("useRoot", false)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("useRoot", on).apply() }
        })
        col.addView(TextView(this).apply {
            text = "Không bật root: chỉ hiện tần số quét màn hình (Hz), không phải FPS của game."
            textSize = 12f
        })

        col.addView(label("Cỡ chữ"))
        col.addView(seek("size", 10, 40, 18))
        col.addView(label("Độ trong suốt"))
        col.addView(seek("alpha", 20, 100, 90))

        col.addView(Button(this).apply {
            text = "Đưa FPS về góc trái trên"
            setOnClickListener {
                prefs.edit().putInt("x", 40).putInt("y", 40)
                    .putLong("pos_reset", System.currentTimeMillis()).apply()
            }
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        sync = true
        power.isChecked = OverlayService.running
        sync = false
    }

    private fun toggle(on: Boolean) {
        if (on) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Cấp quyền hiển thị trên ứng dụng khác trước", Toast.LENGTH_LONG).show()
                sync = true; power.isChecked = false; sync = false
                return
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            startForegroundService(Intent(this, OverlayService::class.java))
        } else {
            stopService(Intent(this, OverlayService::class.java))
        }
    }
}
