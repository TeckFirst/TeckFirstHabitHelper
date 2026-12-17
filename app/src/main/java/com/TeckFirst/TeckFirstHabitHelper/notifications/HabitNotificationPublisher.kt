package com.TeckFirst.TeckFirstHabitHelper.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.TeckFirst.TeckFirstHabitHelper.MainActivity
import com.TeckFirst.TeckFirstHabitHelper.R
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderPlanner

/**
 * Builds, publishes, and dismisses local motivational habit reminder notifications.
 *
 * Includes a "Mark Done" action button wired to [HabitNotificationActionReceiver] so users can
 * record completions and advance their schedule directly from the notification shade.
 */
object HabitNotificationPublisher {

    const val CHANNEL_ID: String = "habit_reminders"
    const val ACTION_MARK_DONE: String = "com.TeckFirst.TeckFirstHabitHelper.ACTION_MARK_DONE"
    const val EXTRA_HABIT_ID: String = "extra_habit_id"

    private const val CHANNEL_NAME: String = "Habit Reminders"
    private const val CHANNEL_DESCRIPTION: String =
        "Warm, encouraging reminders when your habits are due."

    /** Stable notification ID derived from a habit's UUID so updates replace prior alerts cleanly. */
    fun notificationIdFor(habitId: String): Int = habitId.hashCode()

    /**
     * Returns `true` if the app is allowed to post notifications on the current Android API level.
     * On Android 12 and below, runtime `POST_NOTIFICATIONS` permission is not required.
     */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Creates the reminder [NotificationChannel] idempotently on Android 8.0+ (minSdk = 26). */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = CHANNEL_DESCRIPTION
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * Posts a motivational reminder notification for [habit] if notification permission is granted.
     * Silently skips posting when permission is denied so background workers never throw `SecurityException`.
     */
    @SuppressLint("MissingPermission")
    fun showHabitReminder(context: Context, habit: Habit) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)

        val notificationManager = NotificationManagerCompat.from(context)
        if (!notificationManager.areNotificationsEnabled()) return

        val notificationId = notificationIdFor(habit.id)
        val message = HabitReminderPlanner.resolveReminderMessage(habit)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_HABIT_ID, habit.id)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val markDoneIntent = Intent(context, HabitNotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_DONE
            putExtra(EXTRA_HABIT_ID, habit.id)
        }
        val markDonePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId * 31 + 1,
            markDoneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_habit)
            .setContentTitle(habit.title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .addAction(
                R.drawable.ic_notification_habit,
                "Mark Done",
                markDonePendingIntent,
            )
            .build()

        notificationManager.notify(notificationId, notification)
    }

    /** Dismisses any active reminder notification for [habitId]. */
    fun dismissNotification(context: Context, habitId: String) {
        NotificationManagerCompat.from(context).cancel(notificationIdFor(habitId))
    }
}
