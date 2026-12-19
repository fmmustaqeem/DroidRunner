package io.github.m96chan.droidrunner.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.github.m96chan.droidrunner.R

/**
 * Isolated lifecycle scaffold for the future FM Home worker.
 *
 * This service intentionally performs no network requests, task polling,
 * command execution, PRoot access, or device probing. The transport and worker
 * are not implemented yet. It can only remain active after an explicit start
 * action and a separate local opt-in flag; both default to off.
 */
class FmBridgeService : Service() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FmBridgePolicy.ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, false).apply()
                stopSelf(startId)
                return START_NOT_STICKY
            }
        }

        val enabled = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
        if (!FmBridgePolicy.shouldStart(enabled, intent?.action)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startForeground(
            NOTIFICATION_ID,
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_runner)
                .setContentTitle("FM Bridge")
                .setContentText("Enabled · waiting for transport implementation")
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, true).apply()
        // No sticky restart: the owner must explicitly start the bridge again.
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, false).apply()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "FM Bridge",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Status of the separately controlled FM Home bridge."
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val PREFERENCES = "fm_bridge"
        const val KEY_ENABLED = "enabled"
        const val KEY_RUNNING = "running"
        private const val CHANNEL_ID = "fm_bridge"
        private const val NOTIFICATION_ID = 198
    }
}
