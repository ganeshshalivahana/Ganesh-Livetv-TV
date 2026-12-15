package com.ganesh.livetv

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Programme reminder alarms: inexact alarms fired 5 minutes before a
 * programme starts, delivered as a notification that opens the channel
 * in Gnash Live TV. No exact-alarm permission needed (inexact alarms).
 */
object ReminderScheduler {

    const val CHANNEL_ID = "programme_reminders"
    private const val CHANNEL_NAME = "Programme reminders"
    private const val LEAD_MS = 5 * 60_000L

    /**
     * @return true only if an alarm was actually registered. Programmes
     * starting within the lead window fire as soon as possible instead of
     * being silently dropped (callers persist the bell only on true);
     * programmes that already started return false.
     */
    fun schedule(context: Context, channelId: String, channelName: String, title: String, startMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (startMs <= now) return false
        val triggerAt = maxOf(startMs - LEAD_MS, now)
        // Remember the display name so the boot receiver can rebuild the
        // notification text after a reboot (channel lists aren't loaded then).
        context.getSharedPreferences("reminder_names", Context.MODE_PRIVATE)
            .edit().putString(channelId, channelName.take(128)).apply()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, channelId, channelName, title, startMs, create = true) ?: return false
        return try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            true
        } catch (_: SecurityException) {
            // Exact/while-idle restrictions on some OEMs: fall back to plain set.
            try {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun cancel(context: Context, channelId: String, channelName: String, title: String, startMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(context, channelId, channelName, title, startMs, create = false) ?: return
        am.cancel(pi)
        pi.cancel()
    }

    private fun pendingIntent(
        context: Context,
        channelId: String,
        channelName: String,
        title: String,
        startMs: Long,
        create: Boolean,
    ): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.ganesh.livetv.REMINDER"
            putExtra("channel_id", channelId)
            putExtra("channel_name", channelName)
            putExtra("title", title)
            putExtra("start_ms", startMs)
        }
        val flags = if (create) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(
            context,
            (channelId + startMs).hashCode(),
            intent,
            flags,
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
        }
    }
}

/**
 * Re-registers programme reminder alarms after a reboot. AlarmManager alarms
 * don't survive reboot; without this the persisted bells kept showing "on"
 * while nothing ever fired. Keyword-alert keys are forgotten for future
 * programmes so the next launch's keyword effect re-schedules them with
 * their real titles (not recoverable from the alerted key alone).
 */
class BootReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        ReminderScheduler.ensureChannel(context)
        val store = Store(context)
        val names = context.getSharedPreferences("reminder_names", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        store.reminders().forEach { key ->
            val parts = key.split("|", limit = 3)
            if (parts.size == 3) {
                val startMs = parts[1].toLongOrNull()
                if (startMs != null && startMs > now) {
                    val fallbackName = parts[0].substringBefore('@')
                    ReminderScheduler.schedule(
                        context,
                        parts[0],
                        names.getString(parts[0], fallbackName) ?: fallbackName,
                        Uri.decode(parts[2]),
                        startMs,
                    )
                }
            }
        }
        store.forgetFutureAlerted(now)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val channelId = intent.getStringExtra("channel_id").orEmpty()
        val channelName = intent.getStringExtra("channel_name").orEmpty()
        val title = intent.getStringExtra("title").orEmpty()
        val startMs = intent.getLongExtra("start_ms", 0L)

        ReminderScheduler.ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_channel", channelId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            (channelId + startMs).hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { "Starting now" })
            .setContentText(
                buildString {
                    append(channelName)
                    if (startMs > 0) append(" · ").append(Epg.formatTime(startMs))
                },
            )
            .setAutoCancel(true)
            .setContentIntent(contentPi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(
                (channelId + startMs).hashCode(),
                notification,
            )
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted: reminder silently skipped.
        }
    }
}
