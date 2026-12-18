package com.TeckFirst.TeckFirstHabitHelper.domain

import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Pure Kotlin handler for headless notification actions and system-event reminder recovery.
 *
 * Allows the "Mark Done" notification BroadcastReceiver and boot/time-change receivers to share
 * deterministic, unit-tested business logic without duplicating ViewModel code or requiring an Activity.
 */
@OptIn(ExperimentalTime::class, ExperimentalUuidApi::class)
class HabitNotificationActionHandler(
    private val repository: HabitRepository,
    private val reminderScheduler: HabitReminderScheduler = NoOpHabitReminderScheduler,
    private val currentTimeMillisProvider: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
    private val idGenerator: () -> String = { Uuid.random().toString() },
) {

    /**
     * Completes [habitId] directly from a notification action without launching the app:
     * increments [Habit.completedCount], records an immutable [HabitCompletionLog], advances
     * `nextDueTimestamp`, and reschedules the next reminder window.
     *
     * Returns the updated [Habit], or `null` if the habit does not exist or was soft-deleted.
     */
    suspend fun markHabitDoneFromNotification(habitId: String): Habit? {
        val existing = repository.getHabitById(habitId) ?: return null
        if (existing.isDeleted) {
            reminderScheduler.cancelReminder(habitId)
            return null
        }

        val nowMillis = currentTimeMillisProvider()
        val timeZone = timeZoneProvider()
        if (HabitScheduler.isTemporaryHabitFinished(existing, nowMillis, timeZone)) {
            reminderScheduler.cancelReminder(habitId)
            return null
        }
        val scheduledDue = HabitScheduler.resolveEffectiveNextDueTimestamp(existing, timeZone)
        val status = HabitScheduler.determineCompletionStatus(
            scheduledDueTimestamp = scheduledDue,
            actualActionTimestamp = nowMillis,
            intervalUnit = existing.intervalUnit,
            timeZone = timeZone,
        )
        val completionLog = HabitCompletionLog(
            id = idGenerator(),
            habitId = existing.id,
            scheduledDueTimestamp = scheduledDue,
            actualActionTimestamp = nowMillis,
            status = status,
        )
        val updatedHabit = existing.copy(
            lastCompletedEpochDay = HabitScheduler.epochDayFor(nowMillis, timeZone),
            lastCompletedTimestamp = nowMillis,
            nextDueTimestamp = HabitScheduler.calculateNextDueAfterCompletion(
                completedAtMillis = nowMillis,
                intervalValue = existing.intervalValue,
                intervalUnit = existing.intervalUnit,
                timeZone = timeZone,
                scheduledDays = existing.scheduledDays,
                scheduledTimes = existing.scheduledTimes,
                currentDueTimestamp = existing.nextDueTimestamp,
            ),
            completedCount = existing.completedCount + 1,
            updatedAt = nowMillis,
        )

        // Persist parent habit first so the HabitCompletionLog foreign key is guaranteed valid.
        repository.upsertHabit(updatedHabit)
        repository.insertCompletionLog(completionLog)
        val isNowFinished = HabitScheduler.isTemporaryHabitFinished(updatedHabit, nowMillis, timeZone)
        if (updatedHabit.isReminderEnabled && !isNowFinished) {
            reminderScheduler.scheduleReminder(updatedHabit)
        } else {
            reminderScheduler.cancelReminder(updatedHabit.id)
        }
        return updatedHabit
    }

    /**
     * Loads all active habits and reschedules their reminders (used after device reboot,
     * app update, timezone change, or exact-alarm permission grant).
     */
    suspend fun rescheduleAllActiveReminders() {
        val activeHabits = repository.getActiveHabits()
        reminderScheduler.rescheduleAllReminders(activeHabits)
    }
}
