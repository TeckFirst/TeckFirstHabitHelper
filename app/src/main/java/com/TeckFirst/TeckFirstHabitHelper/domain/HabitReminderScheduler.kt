package com.TeckFirst.TeckFirstHabitHelper.domain

/**
 * Platform-independent abstraction for scheduling and cancelling local habit reminders.
 *
 * Implemented on Android by WorkManager + AlarmManager so [com.TeckFirst.TeckFirstHabitHelper.HabitViewModel]
 * and [HabitNotificationActionHandler] remain decoupled from Android system services and trivial to test.
 */
interface HabitReminderScheduler {
    /** Schedules (or replaces) the next reminder for [habit], or cancels if reminders are disabled/ineligible. */
    fun scheduleReminder(habit: Habit)

    /** Cancels any pending WorkManager job or exact alarm associated with [habitId]. */
    fun cancelReminder(habitId: String)

    /** Reconciles reminder schedules for all provided [habits] (e.g. after reboot or timezone change). */
    suspend fun rescheduleAllReminders(habits: List<Habit>)
}

/** Default no-op [HabitReminderScheduler] used in unit tests and Compose previews. */
object NoOpHabitReminderScheduler : HabitReminderScheduler {
    override fun scheduleReminder(habit: Habit) = Unit
    override fun cancelReminder(habitId: String) = Unit
    override suspend fun rescheduleAllReminders(habits: List<Habit>) = Unit
}
