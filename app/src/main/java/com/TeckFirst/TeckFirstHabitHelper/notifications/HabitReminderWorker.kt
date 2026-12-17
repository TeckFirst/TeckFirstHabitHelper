package com.TeckFirst.TeckFirstHabitHelper.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.TeckFirst.TeckFirstHabitHelper.data.HabitDatabase
import com.TeckFirst.TeckFirstHabitHelper.data.RoomHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import kotlinx.datetime.TimeZone

/**
 * [CoroutineWorker] triggered by WorkManager when a scheduled habit reminder becomes due.
 *
 * Re-reads the latest habit state from [HabitDatabase] before notifying so deleted, disabled,
 * or already-completed habits never emit stale notifications, then schedules the next cycle.
 */
class HabitReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val habitId = inputData.getString(KEY_HABIT_ID) ?: return Result.success()
        val database = HabitDatabase.getInstance(applicationContext)
        val repository = RoomHabitRepository(
            habitDao = database.habitDao(),
            completionLogDao = database.habitCompletionLogDao(),
        )
        val habit = repository.getHabitById(habitId) ?: return Result.success()
        if (habit.isDeleted || !habit.isReminderEnabled) return Result.success()

        val nowMillis = System.currentTimeMillis()
        val timeZone = TimeZone.currentSystemDefault()
        if (!HabitScheduler.isCompletedForCurrentCycle(habit, nowMillis, timeZone)) {
            HabitNotificationPublisher.showHabitReminder(applicationContext, habit)
        }

        // Advance planning anchor by 60 seconds so slightly early OS execution never double-fires the same slot.
        AndroidHabitReminderScheduler(applicationContext).scheduleReminderFrom(
            habit = habit,
            referenceNowMillis = nowMillis + RESCHEDULE_BUFFER_MILLIS,
        )
        return Result.success()
    }

    companion object {
        const val KEY_HABIT_ID: String = "habit_id"
        private const val RESCHEDULE_BUFFER_MILLIS: Long = 60_000L
    }
}
