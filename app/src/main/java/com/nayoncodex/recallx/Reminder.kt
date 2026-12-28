package com.nayoncodex.recallx

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Weekly local backup reminder (AlarmManager, no network, no extra dependency).
 * Android may delay alarms under battery limits — this is a reminder, not a guarantee.
 * It never uploads or exports anything by itself; the user exports manually.
 */
object Reminder {
    private const val WEEK_MS = 7L * 24 * 3600 * 1000
    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
        return PendingIntent.getBroadcast(
            context, 7, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
    fun schedule(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + WEEK_MS, pending(context)
        )
    }
    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(context))
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = Prefs(context)
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            if (prefs.reminder) Reminder.schedule(context)
            return
        }
        if (!prefs.reminder) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("backup", "Backup reminder", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = PendingIntent.getActivity(
            context, 8, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val bn = prefs.lang == "bn"
        val notif = android.app.Notification.Builder(context, "backup")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (bn) "RECALLX ব্যাকআপের সময়" else "Time for a RECALLX backup")
            .setContentText(
                if (bn) "অ্যাপ খুলে এনক্রিপ্টেড ব্যাকআপ এক্সপোর্ট করুন।"
                else "Open RECALLX and export an encrypted backup."
            )
            .setContentIntent(open).setAutoCancel(true).build()
        try { nm.notify(7, notif) } catch (e: Exception) { /* permission off */ }
        Reminder.schedule(context)
    }
}
