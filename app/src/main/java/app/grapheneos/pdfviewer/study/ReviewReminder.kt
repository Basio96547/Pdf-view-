package app.grapheneos.pdfviewer.study

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.grapheneos.pdfviewer.LibraryActivity
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.DeckStore
import java.util.Calendar

/** Settings of the daily review reminder. */
data class ReminderSettings(val enabled: Boolean, val hour: Int, val minute: Int)

/**
 * A daily notification that says how many flashcards are due. Uses an inexact alarm (no special
 * permission), set again each time it fires and after the phone restarts.
 */
object ReviewReminder {
    private const val PREFS = "review_reminder"
    private const val CHANNEL = "review"
    private const val NOTIFICATION_ID = 41
    const val ACTION_REMIND = "app.grapheneos.pdfviewer.action.REVIEW_REMINDER"

    fun settings(context: Context): ReminderSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ReminderSettings(prefs.getBoolean("enabled", false), prefs.getInt("hour", 20), prefs.getInt("minute", 0))
    }

    fun save(context: Context, settings: ReminderSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", settings.enabled)
            .putInt("hour", settings.hour)
            .putInt("minute", settings.minute)
            .apply()
        schedule(context)
    }

    /** Sets (or cancels) the alarm for the next reminder time. */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = alarmIntent(context)
        alarms.cancel(pending)
        val settings = settings(context)
        if (!settings.enabled) return
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, settings.hour)
            set(Calendar.MINUTE, settings.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 30_000) add(Calendar.DAY_OF_YEAR, 1)
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Intent that opens the library straight into the review. */
    fun reviewIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        1,
        Intent(context, LibraryActivity::class.java)
            .putExtra(LibraryActivity.EXTRA_OPEN_REVIEW, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Posts the reminder when cards are due; says nothing on days without work. */
    fun notifyDue(context: Context) {
        val due = DeckStore(context).dueCards(System.currentTimeMillis()).size
        if (due == 0 || !canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.reminder_title))
            .setContentText(context.resources.getQuantityString(R.plurals.reminder_due, due, due))
            .setContentIntent(reviewIntent(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }
}

/** Fires the reminder, and sets it again after a restart, an update or a clock change. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReviewReminder.ACTION_REMIND -> {
                val result = goAsync()
                Thread {
                    try {
                        ReviewReminder.notifyDue(context)
                        ReviewWidget.update(context)
                        ReviewReminder.schedule(context)
                    } finally {
                        result.finish()
                    }
                }.start()
            }
            else -> {
                ReviewReminder.schedule(context)
                ReviewWidget.update(context)
            }
        }
    }
}
