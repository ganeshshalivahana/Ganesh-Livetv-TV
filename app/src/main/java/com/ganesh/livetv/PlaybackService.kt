package com.ganesh.livetv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * Foreground service that keeps channel AUDIO playing after the activity is
 * backgrounded (Home key / app switch). The shared [LivePlayerHolder] does
 * the actual playback; this service only keeps the process important enough
 * to survive and shows play/pause + stop controls in the notification.
 */
object PlaybackBridge {
    var holder: LivePlayerHolder? = null
    var store: Store? = null
}

class PlaybackService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val holder = PlaybackBridge.holder
        if (holder == null || holder.player == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                holder.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> holder.togglePlay()
        }
        val notification = buildNotification(holder)
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIF_ID, notification)
            } catch (_: Exception) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun buildNotification(holder: LivePlayerHolder): Notification {
        ensureChannel()
        val channelName = holder.channel?.name ?: "Ganesh Live TV"
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun actionIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
            this, code,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val toggleLabel = if (holder.isPlaying) "Pause" else "Play"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(channelName)
            .setContentText("Playing in background · Ganesh Live TV")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(android.R.drawable.ic_media_pause, toggleLabel, actionIntent(ACTION_TOGGLE, 1))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", actionIntent(ACTION_STOP, 2))
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Background playback", NotificationManager.IMPORTANCE_LOW),
                )
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "background_playback"
        const val NOTIF_ID = 4211
        const val ACTION_TOGGLE = "com.ganesh.livetv.BG_TOGGLE"
        const val ACTION_STOP = "com.ganesh.livetv.BG_STOP"

        fun start(context: android.content.Context) {
            try {
                val intent = Intent(context, PlaybackService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Background-start restrictions on newer Android: audio may
                // still continue while the process lives; degrade gracefully,
                // but leave a log line instead of failing completely silently.
                Log.w("GaneshLiveTV", "Background-audio service start failed: ${e.message}")
            }
        }

        /** Stop the service+notification without touching playback (foreground again). */
        fun stopService(context: android.content.Context) {
            runCatching {
                context.stopService(Intent(context, PlaybackService::class.java))
            }
        }
    }
}
