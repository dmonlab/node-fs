package com.dmonlab.nodefs.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.dmonlab.nodefs.MainActivity
import com.dmonlab.nodefs.R
import com.dmonlab.nodefs.data.LocalServerConfig
import com.dmonlab.nodefs.data.LocalServerManager

class LocalServerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            LocalServerManager.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        // Call startForeground promptly before doing startup work so startForegroundService()
        // never triggers ForegroundServiceDidNotStartInTimeException even if startup fails.
        startForeground(
            NOTIFICATION_ID,
            buildNotification(
                title = "Starting Node FS share",
                text = "Preparing local sharing server…",
                bigText = null,
            ),
        )
        val config = LocalServerConfig(
            rootPath = intent?.getStringExtra(EXTRA_ROOT).orEmpty(),
            port = intent?.getIntExtra(EXTRA_PORT, 8080) ?: 8080,
            username = intent?.getStringExtra(EXTRA_USER).orEmpty(),
            password = intent?.getStringExtra(EXTRA_PASSWORD).orEmpty(),
            readOnly = intent?.getBooleanExtra(EXTRA_READ_ONLY, true) ?: true,
        )
        val started = LocalServerManager.start(config)
        if (!started) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val port = LocalServerManager.state.value.port
        val addresses = LocalServerManager.localAddresses()
        val text = if (addresses.isEmpty()) "http://127.0.0.1:$port" else addresses.joinToString(", ") { "http://$it:$port" }
        startForeground(
            NOTIFICATION_ID,
            buildNotification(
                title = "Node FS share is running",
                text = text,
                bigText = "Sharing ${config.rootPath} at $text",
            ),
        )
        return START_NOT_STICKY
    }

    private fun buildNotification(title: String, text: String, bigText: String?) = run {
        val stopIntent = Intent(this, LocalServerService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openPending = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_cloud)
            .setContentTitle(title)
            .setContentText(text)
            .apply { if (bigText != null) setStyle(NotificationCompat.BigTextStyle().bigText(bigText)) }
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() {
        LocalServerManager.stop()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "Local sharing server", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Shows while Node FS is sharing a folder on the local network."
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "nodefs_local_server"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_STOP = "com.dmonlab.nodefs.action.STOP_LOCAL_SERVER"
        private const val EXTRA_ROOT = "root"
        private const val EXTRA_PORT = "port"
        private const val EXTRA_USER = "user"
        private const val EXTRA_PASSWORD = "password"
        private const val EXTRA_READ_ONLY = "readOnly"

        fun start(context: Context, config: LocalServerConfig) {
            val intent = Intent(context, LocalServerService::class.java)
                .putExtra(EXTRA_ROOT, config.rootPath)
                .putExtra(EXTRA_PORT, config.port)
                .putExtra(EXTRA_USER, config.username)
                .putExtra(EXTRA_PASSWORD, config.password)
                .putExtra(EXTRA_READ_ONLY, config.readOnly)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, LocalServerService::class.java).setAction(ACTION_STOP))
        }
    }
}
