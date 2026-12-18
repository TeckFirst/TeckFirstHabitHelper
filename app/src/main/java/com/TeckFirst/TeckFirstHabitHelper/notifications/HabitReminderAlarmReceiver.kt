package com.TeckFirst.TeckFirstHabitHelper.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabaseProvider
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/**
 * [BroadcastReceiver] invoked by [android.app.AlarmManager] for time-sensitive hourly and
 * prescheduled habit reminders.
 *
 * Verifies the habit is still active, enabled, and uncompleted before posting the notification,
 * then schedules the subsequent reminder window.
 */
class HabitReminderAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REMINDER_ALARM) return
        val habitId = intent.getStringExtra(HabitNotificationPublisher.EXTRA_HABIT_ID) ?: return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val database = HabitDatabaseProvider.getInstance(appContext)
                val repository = RoomHabitRepository(database)
                val habit = repository.getHabitById(habitId) ?: return@launch
                if (habit.isDeleted || !habit.isReminderEnabled) return@launch

                val nowMillis = System.currentTimeMillis()
                val timeZone = TimeZone.currentSystemDefault()
                val scheduler = AndroidHabitReminderScheduler(appContext)
                if (HabitScheduler.isTemporaryHabitFinished(habit, nowMillis, timeZone)) {
                    scheduler.cancelReminder(habit.id)
                    return@launch
                }
                if (!HabitScheduler.isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
                    HabitNotificationPublisher.showHabitReminder(appContext, habit)
                }

                // Buffer anchor by 60 seconds to prevent re-triggering the exact same slot on early wake-ups.
                scheduler.scheduleReminderFrom(
                    habit = habit,
                    referenceNowMillis = nowMillis + RESCHEDULE_BUFFER_MILLIS,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REMINDER_ALARM: String =
            "com.TeckFirst.TeckFirstHabitHelper.ACTION_REMINDER_ALARM"
        private const val RESCHEDULE_BUFFER_MILLIS: Long = 60_000L
    }
}
