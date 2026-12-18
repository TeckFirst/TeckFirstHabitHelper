package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitEndType
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRecoveryEngine
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderPlanner
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime

/**
 * Pure Kotlin unit tests covering V98 Temporary Habits:
 * - Ongoing default semantics and [HabitEndType] storage key parsing.
 * - Session-count completion and reopening when count drops below target.
 * - Inclusive end-date expiration on local calendar boundaries.
 * - Zero-guilt missed-session choices: "Make It Up" vs. "Extend Deadline".
 * - Overdue suppression and reminder cancellation once finished or past end date.
 */
@OptIn(ExperimentalTime::class)
class TemporaryHabitTest {

    private val utc = TimeZone.UTC

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0): Long =
        LocalDateTime(year, month, day, hour, minute)
            .toInstant(utc)
            .toEpochMilliseconds()

    @Test
    fun defaultHabit_isOngoingAndNeverFinishesAutomatically() {
        val habit = Habit(
            id = "ongoing-1",
            title = "Daily Walk",
            completedCount = 100,
        )

        assertEquals(HabitEndType.ONGOING, habit.endType)
        assertNull(habit.targetSessions)
        assertNull(habit.endDateEpochDay)
        assertEquals(0, habit.makeUpPendingCount)
        assertFalse(habit.isTemporary)
        assertFalse(HabitScheduler.isTemporaryHabitFinished(habit, utcMillis(2026, 12, 31), utc))
        assertNull(HabitScheduler.formatTemporaryProgressLabel(habit, utcMillis(2026, 12, 31), utc))

        // Storage key parsing defaults null/blank/unknown safely to ONGOING
        assertEquals(HabitEndType.ONGOING, HabitEndType.fromStorageKey(null))
        assertEquals(HabitEndType.ONGOING, HabitEndType.fromStorageKey(""))
        assertEquals(HabitEndType.ONGOING, HabitEndType.fromStorageKey("unknown"))
        assertEquals(HabitEndType.SESSIONS, HabitEndType.fromStorageKey("sessions"))
        assertEquals(HabitEndType.SESSIONS, HabitEndType.fromStorageKey("SESSIONS"))
        assertEquals(HabitEndType.DATE, HabitEndType.fromStorageKey("date"))
    }

    @Test
    fun sessionBasedTemporaryHabit_finishesAtTargetAndReopensBelowTarget() {
        val now = utcMillis(2026, 12, 18, 12, 0)
        val sixOfSeven = Habit(
            id = "temp-sessions-1",
            title = "Physical Therapy",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            completedCount = 6,
            endType = HabitEndType.SESSIONS,
            targetSessions = 7,
            isReminderEnabled = true,
        )

        assertTrue(sixOfSeven.isTemporary)
        assertFalse(HabitScheduler.isTemporaryHabitFinished(sixOfSeven, now, utc))
        assertEquals("6 of 7 sessions", HabitScheduler.formatTemporaryProgressLabel(sixOfSeven, now, utc))
        assertNotNull(HabitReminderPlanner.calculateNextReminderPlan(sixOfSeven, now, utc))

        // Reaching 7 of 7 transitions to finished and stops reminders
        val sevenOfSeven = sixOfSeven.copy(completedCount = 7)
        assertTrue(HabitScheduler.isTemporaryHabitFinished(sevenOfSeven, now, utc))
        assertEquals("7 of 7 sessions", HabitScheduler.formatTemporaryProgressLabel(sevenOfSeven, now, utc))
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(sevenOfSeven, now, utc))
        assertFalse(HabitRecoveryEngine.assessOverdue(sevenOfSeven, now, utc).isOverdue)

        // Dropping back to 6 of 7 reopens the habit
        val reopened = sevenOfSeven.copy(completedCount = 6)
        assertFalse(HabitScheduler.isTemporaryHabitFinished(reopened, now, utc))
        assertNotNull(HabitReminderPlanner.calculateNextReminderPlan(reopened, now, utc))
    }

    @Test
    fun dateBasedTemporaryHabit_isInclusiveOfEndDateAndFinishesNextCalendarDay() {
        val dec31 = LocalDate(2026, 12, 31)
        val habit = Habit(
            id = "temp-date-1",
            title = "December Mobility Sprint",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            nextDueTimestamp = utcMillis(2026, 12, 31, 0, 0),
            completedCount = 12,
            endType = HabitEndType.DATE,
            endDateEpochDay = dec31.toEpochDays(),
            isReminderEnabled = true,
        )

        // Before end date: active and displays "Ends Dec 31, 2026"
        val dec18 = utcMillis(2026, 12, 18, 8, 0)
        assertFalse(HabitScheduler.isTemporaryHabitFinished(habit, dec18, utc))
        assertEquals("Ends Dec 31, 2026", HabitScheduler.formatTemporaryProgressLabel(habit, dec18, utc))

        // On the end date itself (even at 23:59): still active (inclusive!)
        val dec31Morning = utcMillis(2026, 12, 31, 8, 0)
        val dec31LateNight = utcMillis(2026, 12, 31, 23, 59)
        assertFalse(HabitScheduler.isTemporaryHabitFinished(habit, dec31Morning, utc))
        assertFalse(HabitScheduler.isTemporaryHabitFinished(habit, dec31LateNight, utc))
        assertEquals("Ends today (Dec 31, 2026)", HabitScheduler.formatTemporaryProgressLabel(habit, dec31Morning, utc))
        // At 8:00 AM on Dec 31, the 9:00 AM reminder still fires on Dec 31; at 10:00 AM it would roll to Jan 1 so it stops.
        assertNotNull(HabitReminderPlanner.calculateNextReminderPlan(habit, dec31Morning, utc))
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(habit, utcMillis(2026, 12, 31, 10, 0), utc))

        // Day after end date (Jan 1, 2027 00:00): finished, not overdue, no reminders
        val jan1 = utcMillis(2027, 1, 1, 0, 0)
        assertTrue(HabitScheduler.isTemporaryHabitFinished(habit, jan1, utc))
        assertEquals("Ended Dec 31, 2026", HabitScheduler.formatTemporaryProgressLabel(habit, jan1, utc))
        assertFalse(HabitRecoveryEngine.assessOverdue(habit, jan1, utc).isOverdue)
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(habit, jan1, utc))
    }

    @Test
    fun chooseMakeUp_keepsOriginalDeadlineMarksMakeUpEligibleAndClearsOverdue() {
        val dec31 = LocalDate(2026, 12, 31)
        // Thursday Dec 10, 2026 at 18:00 was missed; now is Friday Dec 11 at 10:00
        val missedThursday = utcMillis(2026, 12, 10, 18, 0)
        val fridayNow = utcMillis(2026, 12, 11, 10, 0)
        val weeklyHabit = Habit(
            id = "temp-thu-1",
            title = "Thursday Guitar Lesson",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            nextDueTimestamp = missedThursday,
            completedCount = 3,
            endType = HabitEndType.DATE,
            endDateEpochDay = dec31.toEpochDays(),
        )

        assertTrue(HabitRecoveryEngine.assessOverdue(weeklyHabit, fridayNow, utc).isOverdue)

        val result = HabitRecoveryEngine.chooseTemporaryMakeUp(
            habit = weeklyHabit,
            existingLogs = emptyList(),
            nowMillis = fridayNow,
            timeZone = utc,
            logId = "missed-log-1",
        )

        // Original deadline and completedCount stay untouched; make-up slot becomes available
        assertEquals(dec31.toEpochDays(), result.updatedHabit.endDateEpochDay)
        assertEquals(3, result.updatedHabit.completedCount)
        assertEquals(1, result.updatedHabit.makeUpPendingCount)
        // Next regular due advances to next Thursday Dec 17 at 18:00
        assertEquals(utcMillis(2026, 12, 17, 18, 0), result.updatedHabit.nextDueTimestamp)
        assertFalse(HabitRecoveryEngine.assessOverdue(result.updatedHabit, fridayNow, utc).isOverdue)
        // Records a single MISSED log for the missed window
        assertNotNull(result.newLog)
        assertEquals(CompletionStatus.MISSED, result.newLog!!.status)
        assertEquals(missedThursday, result.newLog!!.scheduledDueTimestamp)
    }

    @Test
    fun extendDeadline_advancesEndDateByOneScheduleIntervalAcrossCadences() {
        val dec31 = LocalDate(2026, 12, 31) // Thursday
        val fridayNow = utcMillis(2026, 12, 11, 10, 0)

        // 1) Weekly Thursday habit -> +1 week (Thu Jan 7, 2027)
        val weeklyThursday = Habit(
            id = "ext-thu",
            title = "Thursday Therapy",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.THURSDAY),
            scheduledTimes = listOf(LocalTime(18, 0)),
            nextDueTimestamp = utcMillis(2026, 12, 10, 18, 0),
            completedCount = 3,
            endType = HabitEndType.DATE,
            endDateEpochDay = dec31.toEpochDays(),
        )
        val extendedWeekly = HabitRecoveryEngine.extendTemporaryDeadline(
            habit = weeklyThursday,
            existingLogs = emptyList(),
            nowMillis = fridayNow,
            timeZone = utc,
            logId = "ext-log-1",
        )
        assertEquals(LocalDate(2027, 1, 7).toEpochDays(), extendedWeekly.updatedHabit.endDateEpochDay)
        assertEquals(0, extendedWeekly.updatedHabit.makeUpPendingCount)
        assertEquals(3, extendedWeekly.updatedHabit.completedCount)
        assertEquals(utcMillis(2026, 12, 17, 18, 0), extendedWeekly.updatedHabit.nextDueTimestamp)
        assertFalse(HabitRecoveryEngine.assessOverdue(extendedWeekly.updatedHabit, fridayNow, utc).isOverdue)

        // 2) Daily habit -> +1 day (Jan 1, 2027)
        val dailyHabit = Habit(
            id = "ext-daily",
            title = "Daily Stretch",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            nextDueTimestamp = utcMillis(2026, 12, 10, 0, 0),
            completedCount = 5,
            endType = HabitEndType.DATE,
            endDateEpochDay = dec31.toEpochDays(),
        )
        val extendedDaily = HabitRecoveryEngine.extendTemporaryDeadline(
            habit = dailyHabit,
            existingLogs = emptyList(),
            nowMillis = fridayNow,
            timeZone = utc,
            logId = "ext-log-2",
        )
        assertEquals(LocalDate(2027, 1, 1).toEpochDays(), extendedDaily.updatedHabit.endDateEpochDay)
        assertEquals(0, extendedDaily.updatedHabit.makeUpPendingCount)
        assertEquals(5, extendedDaily.updatedHabit.completedCount)

        // 3) Every 3 days habit -> +3 days (Jan 3, 2027)
        val every3DaysHabit = dailyHabit.copy(id = "ext-3d", intervalValue = 3)
        val extended3Days = HabitRecoveryEngine.extendTemporaryDeadline(
            habit = every3DaysHabit,
            existingLogs = emptyList(),
            nowMillis = fridayNow,
            timeZone = utc,
            logId = "ext-log-3",
        )
        assertEquals(LocalDate(2027, 1, 3).toEpochDays(), extended3Days.updatedHabit.endDateEpochDay)
    }
}
