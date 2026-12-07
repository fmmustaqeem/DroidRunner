package io.github.m96chan.droidrunner.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import io.github.m96chan.droidrunner.MainActivity
import io.github.m96chan.droidrunner.runner.RunnerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * User-started informational overlay. It is deliberately independent of
 * RunnerService and native Picture-in-Picture. Dragging is free: there is no
 * edge snapping, automatic repositioning, or automatic launch on app exit.
 */
class FloatingOverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var label: TextView
    private lateinit var params: WindowManager.LayoutParams
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private var attached = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!attached) attachOverlay()
        return START_STICKY
    }

    private fun attachOverlay() {
        windowManager = getSystemService(WindowManager::class.java)
        label = TextView(this).apply {
            setTextColor(0xFFE8EDF7.toInt())
            textSize = 12f
            setPadding(18, 14, 18, 14)
            background = GradientDrawable().apply {
                setColor(0xEE11151F.toInt())
                cornerRadius = 18f
                setStroke(2, 0xFF52D0DB.toInt())
            }
            text = "DroidRunner\nStarting…"
        }

        val position = getSharedPreferences(POSITION_PREFS, MODE_PRIVATE)
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = position.getInt(KEY_X, 24)
            y = position.getInt(KEY_Y, 180)
        }

        label.setOnTouchListener(DragListener())
        runCatching {
            windowManager.addView(label, params)
            attached = true
            isShowing = true
        }.onFailure {
            stopSelf()
            return
        }
        // Restore saved coordinates safely after rotation or display-size
        // changes. The window remains freely movable; only fully off-screen
        // positions are prevented.
        label.post {
            val (x, y) = clampPosition(params.x, params.y)
            params.x = x
            params.y = y
            if (attached) runCatching { windowManager.updateViewLayout(label, params) }
        }

        collector = scope.launch {
            RunnerStatus.snapshot.collect { runner ->
                val job = runner.currentJob?.let { "\n$it" }.orEmpty()
                label.text =
                    "● ${runner.state.label()}$job\nok:${runner.jobsSucceeded}  fail:${runner.jobsFailed}"
            }
        }
    }

    private inner class DragListener : View.OnTouchListener {
        private var downX = 0
        private var downY = 0
        private var startX = 0
        private var startY = 0

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX.toInt()
                    downY = event.rawY.toInt()
                    startX = params.x
                    startY = params.y
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    // Apply the finger delta directly. Do not snap to an edge
                    // or force the window back to its initial coordinates.
                    val (x, y) = clampPosition(
                        startX + event.rawX.toInt() - downX,
                        startY + event.rawY.toInt() - downY,
                    )
                    params.x = x
                    params.y = y
                    if (attached) runCatching { windowManager.updateViewLayout(label, params) }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    savePosition()
                    return true
                }
            }
            return true
        }
    }

    private fun clampPosition(x: Int, y: Int): Pair<Int, Int> {
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - label.width).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - label.height).coerceAtLeast(0)
        return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
    }

    private fun savePosition() {
        getSharedPreferences(POSITION_PREFS, MODE_PRIVATE).edit()
            .putInt(KEY_X, params.x)
            .putInt(KEY_Y, params.y)
            .apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Floating runner window",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Keeps the manually opened runner overlay available." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("DroidRunner floating window")
            .setContentText("Drag the window freely; its position is saved.")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isShowing = false
        collector?.cancel()
        scope.cancel()
        if (attached) runCatching { windowManager.removeView(label) }
        attached = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "droidrunner_floating_overlay"
        private const val NOTIFICATION_ID = 4203
        private const val POSITION_PREFS = "droidrunner_floating_position"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"

        @Volatile
        var isShowing: Boolean = false
            private set
    }
}
