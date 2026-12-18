package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitCompletionLog
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRecoveryEngine
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime

/**
 * Pure Kotlin unit tests for [HabitRecoveryEngine] covering overdue detection across hourly,
 * multi-day, and prescheduled modes, zero streak-punishment (`completedCount` preservation),
 * idempotent `MISSED` logging on guilt-free forward resets, and immediate completion bounce-back.
 */
@OptIn(ExperimentalTime::class)
class HabitRecoveryEngineTest {

    private val utc = TimeZone.UTC

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(utc).toEpochMilliseconds()

    @Test
    fun detectOverdue_hourlyMultiDayAndPrescheduled_neverResetsCompletedCount() {
        // 1. Hourly habit (every 4 hours): due at 12:00, checked at 12:00 (not overdue) vs 14:30 (overdue)
        val hourlyDue = utcMillis(2026, 6, 15, 12, 0)
        val hourlyHabit = Habit(
            id = "hourly-1",
            title = "Hydrate",
            intervalValue = 4,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedTimestamp = utcMillis(2026, 6, 15, 8, 0),
            nextDueTimestamp = hourlyDue,
            completedCount = 14,
            updatedAt = utcMillis(2026, 6, 15, 8, 0),
        )
        assertFalse(HabitRecoveryEngine.assessOverdue(hourlyHabit, hourlyDue, utc).isOverdue)
        val hourlyAssessment = HabitRecoveryEngine.assessOverdue(
            habit = hourlyHabit,
            nowMillis = utcMillis(2026, 6, 15, 14, 30),
            timeZone = utc,
        )
        assertTrue(hourlyAssessment.isOverdue)
        assertEquals(hourlyDue, hourlyAssessment.missedWindowTimestamp)
        assertTrue(hourlyAssessment.overdueSummary.contains("2 hours"))
        assertTrue(hourlyAssessment.encouragementMessage.isNotBlank())
        assertEquals(14, hourlyHabit.completedCount)

        // 2. Multi-day habit (every 3 days): due Thursday June 18; same day evening is NOT overdue, Saturday June 20 IS overdue
        val multiDayDue = LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds()
        val multiDayHabit = Habit(
            id = "multi-1",
            title = "Strength Training",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays(),
            lastCompletedTimestamp = utcMillis(2026, 6, 15, 10, 0),
            nextDueTimestamp = multiDayDue,
            completedCount = 9,
            updatedAt = utcMillis(2026, 6, 15, 10, 0),
        )
        assertFalse(
            HabitRecoveryEngine.assessOverdue(
                habit = multiDayHabit,
                nowMillis = utcMillis(2026, 6, 18, 22, 0),
                timeZone = utc,
            ).isOverdue,
        )
        val multiDayAssessment = HabitRecoveryEngine.assessOverdue(
            habit = multiDayHabit,
            nowMillis = utcMillis(2026, 6, 20, 9, 0),
            timeZone = utc,
        )
        assertTrue(multiDayAssessment.isOverdue)
        assertEquals(multiDayDue, multiDayAssessment.missedWindowTimestamp)
        assertEquals("2 days past due", multiDayAssessment.overdueSummary)
        assertEquals(9, multiDayHabit.completedCount)

        // 3. Prescheduled habit (Mon/Wed/Fri 8:00 AM & 6:00 PM): missed Mon 8:00 AM, checked at Mon 10:00 AM
        val mon800 = utcMillis(2026, 6, 15, 8, 0)
        val prescheduledHabit = Habit(
            id = "presched-1",
            title = "Morning Vitamins",
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0), LocalTime(18, 0)),
            nextDueTimestamp = mon800,
            completedCount = 22,
            updatedAt = utcMillis(2026, 6, 12, 18, 0),
        )
        assertFalse(HabitRecoveryEngine.assessOverdue(prescheduledHabit, mon800, utc).isOverdue)
        val prescheduledAssessment = HabitRecoveryEngine.assessOverdue(
            habit = prescheduledHabit,
            nowMillis = utcMillis(2026, 6, 15, 10, 0),
            timeZone = utc,
        )
        assertTrue(prescheduledAssessment.isOverdue)
        assertEquals(mon800, prescheduledAssessment.missedWindowTimestamp)
        assertEquals("Missed 8:00 AM", prescheduledAssessment.overdueSummary)
        assertEquals(22, prescheduledHabit.completedCount)
    }

    @Test
    fun resetForward_logsSingleMissedEntryPreventsDuplicatesPreservesCountAndAdvancesNextDue() {
        // 1. Multi-day habit missed June 18; user resets forward on June 20 at 10:00 AM
        val missedDue = LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds()
        val nowJune20 = utcMillis(2026, 6, 20, 10, 0)
        val habit = Habit(
            id = "multi-reset",
            title = "Strength Training",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays(),
            lastCompletedTimestamp = utcMillis(2026, 6, 15, 10, 0),
            nextDueTimestamp = missedDue,
            completedCount = 9,
            updatedAt = utcMillis(2026, 6, 15, 10, 0),
        )

        val firstResult = HabitRecoveryEngine.performBounceBack(
            habit = habit,
            mode = BounceBackMode.RESET_FORWARD,
            existingLogs = emptyList(),
            nowMillis = nowJune20,
            timeZone = utc,
            logId = "missed-log-1",
        )

        // Cumulative completedCount is never wiped or decremented
        assertEquals(9, firstResult.updatedHabit.completedCount)
        // Next due advances cleanly 3 days forward from June 20 -> June 23 00:00 UTC
        val expectedJune23 = LocalDate(2026, 6, 23).atStartOfDayIn(utc).toEpochMilliseconds()
        assertEquals(expectedJune23, firstResult.updatedHabit.nextDueTimestamp)
        assertFalse(HabitRecoveryEngine.assessOverdue(firstResult.updatedHabit, nowJune20, utc).isOverdue)

        // Single MISSED log recorded for the missed due window
        val missedLog = firstResult.newLog
        assertNotNull(missedLog)
        assertEquals("missed-log-1", missedLog!!.id)
        assertEquals(CompletionStatus.MISSED, missedLog.status)
        assertEquals(missedDue, missedLog.scheduledDueTimestamp)
        assertEquals(nowJune20, missedLog.actualActionTimestamp)

        // Re-running reset forward against the same missed window with that log already present must NOT create a duplicate MISSED log
        val duplicateAttempt = HabitRecoveryEngine.performBounceBack(
            habit = habit,
            mode = BounceBackMode.RESET_FORWARD,
            existingLogs = listOf(missedLog),
            nowMillis = nowJune20,
            timeZone = utc,
            logId = "missed-log-duplicate",
        )
        assertNull(duplicateAttempt.newLog)
        assertEquals(9, duplicateAttempt.updatedHabit.completedCount)
        assertEquals(expectedJune23, duplicateAttempt.updatedHabit.nextDueTimestamp)

        // 2. Prescheduled habit (Mon/Wed/Fri 8:00 AM, 6:00 PM) missed Mon 8:00 AM; reset at Mon 10:00 AM -> advances to Mon 6:00 PM
        val prescheduled = Habit(
            id = "presched-reset",
            title = "Vitamins",
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0), LocalTime(18, 0)),
            nextDueTimestamp = utcMillis(2026, 6, 15, 8, 0),
            completedCount = 5,
        )
        val prescheduledResult = HabitRecoveryEngine.performBounceBack(
            habit = prescheduled,
            mode = BounceBackMode.RESET_FORWARD,
            existingLogs = emptyList(),
            nowMillis = utcMillis(2026, 6, 15, 10, 0),
            timeZone = utc,
            logId = "missed-log-2",
        )
        assertEquals(5, prescheduledResult.updatedHabit.completedCount)
        assertEquals(utcMillis(2026, 6, 15, 18, 0), prescheduledResult.updatedHabit.nextDueTimestamp)
        assertEquals(CompletionStatus.MISSED, prescheduledResult.newLog?.status)

        // 3. Hourly habit (every 4 hours) missed 12:00; reset at 15:00 -> advances cleanly to 19:00
        val hourly = Habit(
            id = "hourly-reset",
            title = "Hydrate",
            intervalValue = 4,
            intervalUnit = IntervalUnit.HOURS,
            nextDueTimestamp = utcMillis(2026, 6, 15, 12, 0),
            completedCount = 7,
        )
        val hourlyResult = HabitRecoveryEngine.performBounceBack(
            habit = hourly,
            mode = BounceBackMode.RESET_FORWARD,
            existingLogs = emptyList(),
            nowMillis = utcMillis(2026, 6, 15, 15, 0),
            timeZone = utc,
            logId = "missed-log-3",
        )
        assertEquals(7, hourlyResult.updatedHabit.completedCount)
        assertEquals(utcMillis(2026, 6, 15, 19, 0), hourlyResult.updatedHabit.nextDueTimestamp)
        assertEquals(CompletionStatus.MISSED, hourlyResult.newLog?.status)
    }

    @Test
    fun completeNow_logsCompletedLateIncrementsCountAndSetsNextFutureWindow() {
        // Daily habit missed Monday June 15; user clicks "Get Back on Track -> Complete Now" on Wednesday June 17 at 11:00 AM
        val missedDue = LocalDate(2026, 6, 15).atStartOfDayIn(utc).toEpochMilliseconds()
        val nowJune17 = utcMillis(2026, 6, 17, 11, 0)
        val dailyHabit = Habit(
            id = "daily-complete",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 14).toEpochDays(),
            lastCompletedTimestamp = utcMillis(2026, 6, 14, 9, 0),
            nextDueTimestamp = missedDue,
            completedCount = 12,
            updatedAt = utcMillis(2026, 6, 14, 9, 0),
        )

        val result = HabitRecoveryEngine.performBounceBack(
            habit = dailyHabit,
            mode = BounceBackMode.COMPLETE_NOW,
            existingLogs = emptyList(),
            nowMillis = nowJune17,
            timeZone = utc,
            logId = "late-log-1",
        )

        assertEquals(13, result.updatedHabit.completedCount)
        assertEquals(nowJune17, result.updatedHabit.lastCompletedTimestamp)
        assertEquals(LocalDate(2026, 6, 17).toEpochDays(), result.updatedHabit.lastCompletedEpochDay)
        // Next due advances to tomorrow (Thursday June 18 00:00 UTC)
        val expectedJune18 = LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds()
        assertEquals(expectedJune18, result.updatedHabit.nextDueTimestamp)
        assertFalse(HabitRecoveryEngine.assessOverdue(result.updatedHabit, nowJune17, utc).isOverdue)

        val log = result.newLog
        assertNotNull(log)
        assertEquals("late-log-1", log!!.id)
        assertEquals(CompletionStatus.COMPLETED_LATE, log.status)
        assertEquals(missedDue, log.scheduledDueTimestamp)
        assertEquals(nowJune17, log.actualActionTimestamp)
    }

    @Test
    fun existingMissedLogForDifferentWindow_doesNotBlockLoggingCurrentMissedWindow() {
        val olderMissedDue = LocalDate(2026, 6, 10).atStartOfDayIn(utc).toEpochMilliseconds()
        val currentMissedDue = LocalDate(2026, 6, 15).atStartOfDayIn(utc).toEpochMilliseconds()
        val nowJune17 = utcMillis(2026, 6, 17, 9, 0)
        val olderLog = HabitCompletionLog(
            id = "old-missed",
            habitId = "daily-1",
            scheduledDueTimestamp = olderMissedDue,
            actualActionTimestamp = utcMillis(2026, 6, 12, 9, 0),
            status = CompletionStatus.MISSED,
        )
        val habit = Habit(
            id = "daily-1",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            nextDueTimestamp = currentMissedDue,
            completedCount = 4,
        )

        val result = HabitRecoveryEngine.performBounceBack(
            habit = habit,
            mode = BounceBackMode.RESET_FORWARD,
            existingLogs = listOf(olderLog),
            nowMillis = nowJune17,
            timeZone = utc,
            logId = "new-missed",
        )
        assertNotNull(result.newLog)
        assertEquals(currentMissedDue, result.newLog?.scheduledDueTimestamp)
        assertEquals(CompletionStatus.MISSED, result.newLog?.status)
    }
}
