package com.TeckFirst.TeckFirstHabitHelper.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderPlanner
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler
import kotlinx.datetime.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Android implementation of [HabitReminderScheduler] combining WorkManager (for reliable
 * daily/multi-day reminders and fallback scheduling) with [AlarmManager] exact alarms
 * (for time-sensitive hourly and prescheduled habits when permitted).
 */
class AndroidHabitReminderScheduler(
    context: Context,
    private val currentTimeMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
) : HabitReminderScheduler {

    private val appContext: Context = context.applicationContext
    private val workManager: WorkManager = WorkManager.getInstance(appContext)
    private val alarmManager: AlarmManager? =
        appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    override fun scheduleReminder(habit: Habit) {
        scheduleReminderFrom(habit = habit, referenceNowMillis = currentTimeMillisProvider())
    }

    /**
     * Schedules the next reminder for [habit] using [referenceNowMillis] as the planning anchor.
     * Background triggers pass `now + 60s` after firing so slight OS early-delivery jitter never
     * double-schedules the same slot.
     */
    internal fun scheduleReminderFrom(habit: Habit, referenceNowMillis: Long) {
        cancelReminder(habit.id)

        val plan = HabitReminderPlanner.calculateNextReminderPlan(
            habit = habit,
            nowMillis = referenceNowMillis,
            timeZone = timeZoneProvider(),
        ) ?: return

        if (plan.useExactAlarm && canUseExactAlarms()) {
            val pendingIntent = buildAlarmPendingIntent(habit.id)
            try {
                alarmManager?.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    plan.triggerAtMillis,
                    pendingIntent,
                )
                return
            } catch (_: SecurityException) {
                // Gracefully fall back to WorkManager if exact-alarm permission was revoked mid-call.
            }
        }

        val request = OneTimeWorkRequestBuilder<HabitReminderWorker>()
            .setInitialDelay(plan.delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(HabitReminderWorker.KEY_HABIT_ID to habit.id))
            .addTag(WORK_TAG_HABIT_REMINDER)
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(habit.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelReminder(habitId: String) {
        workManager.cancelUniqueWork(uniqueWorkName(habitId))
        alarmManager?.cancel(buildAlarmPendingIntent(habitId))
    }

    override suspend fun rescheduleAllReminders(habits: List<Habit>) {
        habits.forEach { habit ->
            if (habit.isReminderEnabled && !habit.isDeleted) {
                scheduleReminder(habit)
            } else {
                cancelReminder(habit.id)
            }
        }
    }

    private fun canUseExactAlarms(): Boolean {
        val manager = alarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun buildAlarmPendingIntent(habitId: String): PendingIntent {
        val intent = Intent(appContext, HabitReminderAlarmReceiver::class.java).apply {
            action = HabitReminderAlarmReceiver.ACTION_REMINDER_ALARM
            putExtra(HabitNotificationPublisher.EXTRA_HABIT_ID, habitId)
        }
        return PendingIntent.getBroadcast(
            appContext,
            habitId.hashCode() * 31 + 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val WORK_TAG_HABIT_REMINDER = "habit_reminder"
        private fun uniqueWorkName(habitId: String): String = "habit_reminder_$habitId"
    }
}
