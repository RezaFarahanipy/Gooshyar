package ir.gooshyar

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.TileService
import android.view.*
import android.widget.TextView
import kotlin.math.abs

fun assistIntent(c: Context): Intent = Intent(c, MainActivity::class.java).setAction(Intent.ACTION_ASSIST)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** A draggable orb over other apps; a tap opens Gooshyar and starts listening. */
class FloatingService : Service() {
    private var view: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("float", "دکمه‌ی شناور", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, FloatingService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "float").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("گوشیار آماده است").addAction(Notification.Action.Builder(null, "بستن دکمه", stop).build()).build())

        val windows = getSystemService(WindowManager::class.java)
        val size = (60 * resources.displayMetrics.density).toInt()
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.LEFT
        params.x = 0; params.y = size * 4
        val orb = TextView(this).apply {
            text = "🔮"; textSize = 26f; gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF38BDF8.toInt(), 0xFF5B21B6.toInt())).apply { shape = GradientDrawable.OVAL }
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        orb.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > 16 || abs(dy) > 16) moved = true
                    if (moved) { params.x = startX + dx.toInt(); params.y = startY + dy.toInt(); windows.updateViewLayout(v, params) }
                }
                MotionEvent.ACTION_UP -> if (!moved) startActivity(assistIntent(this))
            }
            true
        }
        try { windows.addView(orb, params); view = orb } catch (e: Exception) { stopSelf() }
        instance = this
        visible(!appOpen)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            getSharedPreferences("gooshyar", MODE_PRIVATE).edit().putBoolean("floating", false).apply()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun visible(show: Boolean) { view?.visibility = if (show) View.VISIBLE else View.GONE }

    override fun onDestroy() {
        view?.let { getSystemService(WindowManager::class.java).removeView(it) }
        view = null; instance = null
        super.onDestroy()
    }

    companion object {
        private var instance: FloatingService? = null
        /** The bubble hides while the app itself is on screen. */
        var appOpen = false
            set(value) { field = value; instance?.visible(!value) }
    }
}

/** Quick Settings tile. */
class AssistTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
            PendingIntent.getActivity(this, 0, assistIntent(this), PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(assistIntent(this))
    }
}
