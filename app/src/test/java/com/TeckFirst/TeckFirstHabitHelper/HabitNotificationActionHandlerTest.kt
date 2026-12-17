package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitNotificationActionHandler
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.InMemoryHabitRepository
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime

/**
 * Unit tests for [HabitNotificationActionHandler] verifying the headless "Mark Done"
 * notification action and boot-time reminder rescheduling.
 */
@OptIn(ExperimentalTime::class)
class HabitNotificationActionHandlerTest {

    private val utc = TimeZone.UTC

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(utc).toEpochMilliseconds()

    @Test
    fun markHabitDoneFromNotification_incrementsCountAppendsLogAdvancesDueAndReschedules() = runTest {
        val scheduledSlot = utcMillis(2026, 6, 15, 8, 0) // Monday 8:00 AM
        val completedAt = utcMillis(2026, 6, 15, 8, 10)   // Monday 8:10 AM (10 min after slot -> LATE)
        val initialHabit = Habit(
            id = "habit-vitamins",
            title = "Take Vitamins",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0), LocalTime(18, 0)),
            nextDueTimestamp = scheduledSlot,
            completedCount = 4,
            updatedAt = scheduledSlot,
            isReminderEnabled = true,
            customReminderMessage = "Quick vitamin boost!",
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(initialHabit))
        val fakeScheduler = RecordingReminderScheduler()
        val handler = HabitNotificationActionHandler(
            repository = repository,
            reminderScheduler = fakeScheduler,
            currentTimeMillisProvider = { completedAt },
            timeZoneProvider = { utc },
            idGenerator = { "log-notif-1" },
        )

        val updated = handler.markHabitDoneFromNotification("habit-vitamins")

        assertNotNull(updated)
        assertEquals(5, updated!!.completedCount)
        assertEquals(completedAt, updated.lastCompletedTimestamp)
        // Next slot after Monday 8:00 AM is Monday 6:00 PM
        assertEquals(utcMillis(2026, 6, 15, 18, 0), updated.nextDueTimestamp)

        // Verify persisted habit and appended HabitCompletionLog
        val persisted = repository.getHabitById("habit-vitamins")!!
        assertEquals(5, persisted.completedCount)
        assertEquals(utcMillis(2026, 6, 15, 18, 0), persisted.nextDueTimestamp)

        val logs = repository.getCompletionLogs("habit-vitamins")
        assertEquals(1, logs.size)
        assertEquals("log-notif-1", logs.single().id)
        assertEquals(scheduledSlot, logs.single().scheduledDueTimestamp)
        assertEquals(completedAt, logs.single().actualActionTimestamp)
        assertEquals(CompletionStatus.COMPLETED_LATE, logs.single().status)

        // Verify next reminder window was scheduled automatically
        assertEquals(listOf(persisted), fakeScheduler.scheduledHabits)
    }

    @Test
    fun markHabitDoneFromNotification_forHourlyHabit_advancesDueByIntervalAndLogsOnTime() = runTest {
        val dueAt = utcMillis(2026, 6, 15, 12, 0)
        val completedAt = utcMillis(2026, 6, 15, 12, 0) // Exactly on time
        val hourlyHabit = Habit(
            id = "habit-water",
            title = "Hydrate",
            intervalValue = 3,
            intervalUnit = IntervalUnit.HOURS,
            nextDueTimestamp = dueAt,
            completedCount = 2,
            isReminderEnabled = true,
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(hourlyHabit))
        val fakeScheduler = RecordingReminderScheduler()
        val handler = HabitNotificationActionHandler(
            repository = repository,
            reminderScheduler = fakeScheduler,
            currentTimeMillisProvider = { completedAt },
            timeZoneProvider = { utc },
            idGenerator = { "log-water-1" },
        )

        val updated = handler.markHabitDoneFromNotification("habit-water")!!
        assertEquals(3, updated.completedCount)
        assertEquals(utcMillis(2026, 6, 15, 15, 0), updated.nextDueTimestamp)

        val log = repository.getCompletionLogs("habit-water").single()
        assertEquals(CompletionStatus.COMPLETED_ON_TIME, log.status)
        assertEquals(1, fakeScheduler.scheduledHabits.size)
    }

    @Test
    fun markHabitDoneFromNotification_ignoresDeletedOrMissingHabitAndCancelsDeletedReminder() = runTest {
        val deletedHabit = Habit(
            id = "habit-deleted",
            title = "Old Habit",
            isDeleted = true,
            isReminderEnabled = true,
        )
        val repository = InMemoryHabitRepository(initialHabits = listOf(deletedHabit))
        val fakeScheduler = RecordingReminderScheduler()
        val handler = HabitNotificationActionHandler(
            repository = repository,
            reminderScheduler = fakeScheduler,
            currentTimeMillisProvider = { utcMillis(2026, 6, 15, 9, 0) },
            timeZoneProvider = { utc },
        )

        assertNull(handler.markHabitDoneFromNotification("missing-id"))
        assertNull(handler.markHabitDoneFromNotification("habit-deleted"))
        assertEquals(listOf("habit-deleted"), fakeScheduler.cancelledHabitIds)
        assertTrue(repository.getCompletionLogs("habit-deleted").isEmpty())
    }

    @Test
    fun rescheduleAllActiveReminders_passesOnlyActiveHabitsToScheduler() = runTest {
        val active = Habit(id = "a1", title = "Walk", isReminderEnabled = true)
        val deleted = Habit(id = "d1", title = "Deleted", isReminderEnabled = true, isDeleted = true)
        val repository = InMemoryHabitRepository(initialHabits = listOf(active, deleted))
        val fakeScheduler = RecordingReminderScheduler()
        val handler = HabitNotificationActionHandler(
            repository = repository,
            reminderScheduler = fakeScheduler,
        )

        handler.rescheduleAllActiveReminders()
        assertEquals(listOf(active), fakeScheduler.rescheduledBatch)
    }

    private class RecordingReminderScheduler : HabitReminderScheduler {
        val scheduledHabits = mutableListOf<Habit>()
        val cancelledHabitIds = mutableListOf<String>()
        var rescheduledBatch: List<Habit> = emptyList()

        override fun scheduleReminder(habit: Habit) {
            scheduledHabits += habit
        }

        override fun cancelReminder(habitId: String) {
            cancelledHabitIds += habitId
        }

        override suspend fun rescheduleAllReminders(habits: List<Habit>) {
            rescheduledBatch = habits
        }
    }
}
