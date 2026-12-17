package com.TeckFirst.TeckFirstHabitHelper.notifications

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
 * [BroadcastReceiver] handling the "Mark Done" notification action button without launching the app.
 *
 * Delegates persistence, [com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog] insertion,
 * and next-window rescheduling to [HabitNotificationActionHandler], then dismisses the notification.
 */
class HabitNotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HabitNotificationPublisher.ACTION_MARK_DONE) return
        val habitId = intent.getStringExtra(HabitNotificationPublisher.EXTRA_HABIT_ID) ?: return

        val appContext = context.applicationContext
        // Dismiss immediately for instant feedback in the notification shade.
        HabitNotificationPublisher.dismissNotification(appContext, habitId)

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val database = HabitDatabase.getInstance(appContext)
                val repository = RoomHabitRepository(
                    habitDao = database.habitDao(),
                    completionLogDao = database.habitCompletionLogDao(),
                )
                val scheduler = AndroidHabitReminderScheduler(appContext)
                val handler = HabitNotificationActionHandler(
                    repository = repository,
                    reminderScheduler = scheduler,
                )
                handler.markHabitDoneFromNotification(habitId)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
