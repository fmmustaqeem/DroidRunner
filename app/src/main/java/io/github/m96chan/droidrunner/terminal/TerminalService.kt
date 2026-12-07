package io.github.m96chan.droidrunner.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.m96chan.droidrunner.MainActivity
import io.github.m96chan.droidrunner.runner.RunnerCommand
import io.github.m96chan.droidrunner.runtime.RuntimeInstaller
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the interactive Ubuntu shell independently of the Activity/Compose
 * lifetime. Removing the app task or navigating away from Terminal therefore
 * does not close the shell; Android may still stop any app process under
 * pressure, and a force-stop always terminates it.
 */
class TerminalService : Service() {
    fun interface OutputListener {
        fun onLine(line: String)
    }

    inner class LocalBinder : Binder() {
        fun getService(): TerminalService = this@TerminalService
    }

    private val binder = LocalBinder()
    private val listeners = CopyOnWriteArraySet<OutputListener>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionLock = Any()
    @Volatile private var process: Process? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var sessionClosed: AtomicBoolean? = null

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
        if (!isRunning()) {
            runCatching { startShell() }
                .onFailure { publishLine("[terminal start error] ${it.message}") }
        }
        // A system recreation starts a fresh shell; it cannot resurrect the
        // old child process or its in-memory command/job state.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    /**
     * Register and snapshot atomically with publishLine(). This closes the
     * startup race where the service could print the shell-ready banner before
     * the Activity finished binding, leaving the UI transcript stale.
     */
    fun addOutputListener(listener: OutputListener): List<String> =
        synchronized(HISTORY_LOCK) {
            listeners.add(listener)
            getSharedPreferences(HISTORY_PREFS, MODE_PRIVATE)
                .getString(HISTORY_KEY, "")
                .orEmpty()
                .takeIf { it.isNotEmpty() }
                ?.split('\n')
                ?.takeLast(HISTORY_LIMIT)
                .orEmpty()
        }

    fun removeOutputListener(listener: OutputListener) {
        synchronized(HISTORY_LOCK) {
            listeners.remove(listener)
        }
    }

    fun isRunning(): Boolean = process?.isAlive == true

    fun startShell() {
        synchronized(sessionLock) {
            if (process?.isAlive == true) return
            val runtime = RuntimeInstaller(this)
            check(runtime.installed) { "Linux runtime is not installed." }
            val closed = AtomicBoolean(false)
            sessionClosed = closed
            val command = RunnerCommand.prootCommand(
                nativeDir = applicationInfo.nativeLibraryDir,
                prootTmpDir = File(cacheDir, "proot-tmp").apply { mkdirs() }.absolutePath,
                dir = runtime.runtimeDir,
                command = listOf("/bin/bash", "--noprofile", "--norc"),
            )
            command.environment()["TERM"] = "dumb"
            command.redirectErrorStream(true)
            val running = command.start()
            process = running
            writer = BufferedWriter(OutputStreamWriter(running.outputStream))
            Thread({
                try {
                    BufferedReader(InputStreamReader(running.inputStream)).useLines { lines ->
                        lines.forEach { if (!closed.get()) publishLine(it) }
                    }
                } catch (failure: Throwable) {
                    if (!closed.get()) publishLine("[terminal read error] ${failure.message}")
                } finally {
                    synchronized(sessionLock) {
                        if (process === running) {
                            process = null
                            writer = null
                        }
                    }
                    if (!closed.get()) publishLine("[shell exited]")
                }
            }, "DroidRunner-Terminal-Output").apply {
                isDaemon = true
                start()
            }
        }
        publishLine("Ubuntu shell ready. Type commands below.")
    }

    fun send(command: String) {
        synchronized(sessionLock) {
            check(process?.isAlive == true && sessionClosed?.get() == false) { "Terminal is stopped." }
            val output = writer ?: error("Terminal has not started.")
            output.write(command)
            output.newLine()
            output.flush()
        }
        // The service is the single owner of the persisted transcript. Echo
        // commands here so UI recreation cannot overwrite or omit them.
        publishLine("$ $command")
    }

    fun stopShell() {
        val running: Process?
        synchronized(sessionLock) {
            sessionClosed?.set(true)
            sessionClosed = null
            running = process
            process = null
            runCatching { writer?.close() }
            writer = null
        }
        if (running != null) {
            runCatching {
                if (!running.waitFor(700, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    running.destroy()
                    if (!running.waitFor(700, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                        running.destroyForcibly()
                    }
                }
            }
        }
        publishLine("[terminal stopped]")
    }

    private fun publishLine(line: String) {
        synchronized(HISTORY_LOCK) {
            val prefs = getSharedPreferences(HISTORY_PREFS, MODE_PRIVATE)
            val old = prefs.getString(HISTORY_KEY, "").orEmpty()
            val next = (if (old.isEmpty()) listOf(line) else old.split('\n') + line)
                .takeLast(HISTORY_LIMIT)
                .joinToString("\n")
            prefs.edit().putString(HISTORY_KEY, next).apply()
            // Keep persistence and listener delivery ordered against atomic
            // addOutputListener() registration to prevent duplicate/missed lines.
            listeners.forEach { listener ->
                mainHandler.post { if (listeners.contains(listener)) listener.onLine(line) }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Ubuntu Terminal",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = "Keeps the user-started Ubuntu terminal session available." }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("DroidRunner Ubuntu Terminal")
            .setContentText("Terminal session is running in the background")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopShell()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "droidrunner_terminal"
        private const val NOTIFICATION_ID = 4202
        private const val HISTORY_PREFS = "fm_droid_terminal_history"
        private const val HISTORY_KEY = "output_lines"
        private const val HISTORY_LIMIT = 1200
        private val HISTORY_LOCK = Any()
    }
}
