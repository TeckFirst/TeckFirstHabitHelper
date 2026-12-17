package com.TeckFirst.TeckFirstHabitHelper.notifications

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitNotificationActionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * [BroadcastReceiver] that restores all active habit reminders after device reboot,
 * package upgrade, wall-clock/timezone changes, or exact-alarm permission changes.
 */
class HabitBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                HabitNotificationPublisher.ensureChannel(appContext)
                val database = HabitDatabase.getInstance(appContext)
                val repository = RoomHabitRepository(
                    habitDao = database.habitDao(),
                    completionLogDao = database.habitCompletionLogDao(),
                )
                val handler = HabitNotificationActionHandler(
                    repository = repository,
                    reminderScheduler = AndroidHabitReminderScheduler(appContext),
                )
                handler.rescheduleAllActiveReminders()
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
