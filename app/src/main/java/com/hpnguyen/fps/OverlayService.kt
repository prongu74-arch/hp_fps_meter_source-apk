package com.hpnguyen.fps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView

class OverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        const val ACTION_TOGGLE_LOCK = "toggle_lock"
        const val CHANNEL = "fps_meter"
        @Volatile var running = false
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var lp: WindowManager.LayoutParams
    private var tv: TextView? = null
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var alive = false
    private var worker: Thread? = null

    // đo tần số quét (không cần root)
    private var frames = 0
    private var lastNs = 0L
    @Volatile private var hz = 0
    private val frameCb = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            frames++
            if (lastNs == 0L) lastNs = t
            if (t - lastNs >= 1_000_000_000L) {
                hz = Math.round(frames * 1e9 / (t - lastNs)).toInt()
                frames = 0; lastNs = t
            }
            if (alive) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences("fps", MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "FPS Meter", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)

        if (intent?.action == ACTION_TOGGLE_LOCK) {
            prefs.edit().putBoolean("locked", !prefs.getBoolean("locked", true)).apply()
        }
        if (tv == null) addOverlay()
        if (!alive) {
            alive = true
            running = true
            Choreographer.getInstance().postFrameCallback(frameCb)
            worker = Thread { loop() }.also { it.isDaemon = true; it.start() }
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        fun pi(code: Int, action: String) = PendingIntent.getService(
            this, code, Intent(this, OverlayService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("HP FPS đang chạy")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_lock_lock),
                    "Khoá / Mở khoá kéo", pi(1, ACTION_TOGGLE_LOCK)
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun flagsFor(locked: Boolean): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (locked) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return f
    }

    private fun addOverlay() {
        val t = TextView(this).apply {
            text = "-- FPS"
            setTextColor(Color.parseColor("#7CFFB2"))
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(150, 10, 18, 48)); cornerRadius = dp(10).toFloat()
            }
        }
        lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flagsFor(prefs.getBoolean("locked", true)), PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 40); y = prefs.getInt("y", 40)
        }
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        t.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = sx + (e.rawX - tx).toInt(); lp.y = sy + (e.rawY - ty).toInt()
                    wm.updateViewLayout(t, lp); true
                }
                MotionEvent.ACTION_UP -> { prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply(); true }
                else -> false
            }
        }
        tv = t
        applyStyle()
        wm.addView(t, lp)
    }

    private fun applyStyle() {
        tv?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, prefs.getInt("size", 18).toFloat())
        tv?.alpha = prefs.getInt("alpha", 90) / 100f
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        val t = tv ?: return
        when (key) {
            "size", "alpha" -> applyStyle()
            "locked" -> { lp.flags = flagsFor(prefs.getBoolean("locked", true)); wm.updateViewLayout(t, lp) }
            "pos_reset" -> { lp.x = 40; lp.y = 40; wm.updateViewLayout(t, lp) }
            "useRoot" -> rootFails = 0
        }
    }

    // ---------------- đo FPS ----------------
    @Volatile private var rootFails = 0

    private fun loop() {
        var layer: String? = null
        var lastFind = 0L
        while (alive) {
            var fps = -1
            var unit = "Hz"
            if (prefs.getBoolean("useRoot", false) && rootFails < 3) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (layer == null || now - lastFind > 3000) { layer = findLayer(); lastFind = now }
                val l = layer
                if (l != null) {
                    val v = measure(l)
                    if (v >= 0) { fps = v; unit = "FPS"; rootFails = 0 } else layer = null
                } else rootFails++
            }
            if (fps < 0) fps = hz
            val text = "$fps $unit"
            ui.post { tv?.text = text }
            try { Thread.sleep(1000) } catch (e: InterruptedException) { return }
        }
    }

    private fun su(cmd: String): String? = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        if (p.exitValue() == 0) out else null
    } catch (e: Exception) { null }

    private fun findLayer(): String? {
        val focus = su("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'") ?: return null
        val pkg = Regex("""([A-Za-z][A-Za-z0-9_.]*)/""").find(focus)?.groupValues?.get(1) ?: return null
        if (pkg == packageName) return null
        val list = su("dumpsys SurfaceFlinger --list") ?: return null
        val lines = list.lines().map { it.trim() }.filter { it.contains(pkg) }
        val ordered = lines.filter { it.startsWith("SurfaceView") } +
                lines.filter { !it.startsWith("SurfaceView") && !it.startsWith("Background") && !it.contains("Bounds") }
        for (c in ordered.take(5)) if (measure(c) >= 0) return c
        return null
    }

    private fun measure(layer: String): Int {
        val q = layer.replace("'", "'\\''")
        val out = su("dumpsys SurfaceFlinger --latency '$q'") ?: return -1
        val ts = out.lines().drop(1).mapNotNull {
            val p = it.trim().split(Regex("\\s+"))
            if (p.size >= 3) p[1].toLongOrNull() else null
        }.filter { it > 0 && it != Long.MAX_VALUE }.sorted()
        if (ts.size < 2) return -1
        val last = ts.last()
        if (System.nanoTime() - last > 2_000_000_000L) return 0
        val w = ts.filter { it >= last - 1_000_000_000L }
        if (w.size < 2) return -1
        return Math.round((w.size - 1) * 1e9 / (w.last() - w.first())).toInt()
    }

    override fun onDestroy() {
        alive = false
        running = false
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        Choreographer.getInstance().removeFrameCallback(frameCb)
        worker?.interrupt()
        tv?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        tv = null
        super.onDestroy()
    }
}
