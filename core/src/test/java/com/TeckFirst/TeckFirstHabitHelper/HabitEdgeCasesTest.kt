package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.BounceBackMode
import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitRecoveryEngine
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Pure Kotlin edge-case unit tests for [HabitScheduler] and [HabitRecoveryEngine] with zero
 * `android.*` imports.
 *
 * Verifies hourly rollovers, multi-day intervals across calendar boundaries, prescheduled slots
 * spanning midnight/weekends/DST transitions, timezone travel shifts, and bounce-back resets.
 */
@OptIn(ExperimentalTime::class)
class HabitEdgeCasesTest {

    private val newYork = TimeZone.of("America/New_York")
    private val tokyo = TimeZone.of("Asia/Tokyo")
    private val losAngeles = TimeZone.of("America/Los_Angeles")

    private fun localMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int = 0,
        zone: TimeZone = newYork,
    ): Long = LocalDateTime(year, month, day, hour, minute).toInstant(zone).toEpochMilliseconds()

    @Test
    fun hourlyRollover_acrossMidnightAndDaylightSavingTransitions_preservesExactElapsedHours() {
        // Spring-forward night in America/New_York: 2026-03-08 02:00 jumps to 03:00 EDT.
        val completedBeforeSpringForward = localMillis(2026, 3, 8, 1, 30, newYork) // 06:30 UTC
        val nextDueSpring = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedBeforeSpringForward,
            intervalValue = 2,
            intervalUnit = IntervalUnit.HOURS,
            timeZone = newYork,
        )!!
        // 2 elapsed hours after 01:30 EST (06:30 UTC) is 04:30 EDT (08:30 UTC).
        assertEquals(2L * 3_600_000L, nextDueSpring - completedBeforeSpringForward)
        val springLocal = Instant.fromEpochMilliseconds(nextDueSpring).toLocalDateTime(newYork)
        assertEquals(4, springLocal.hour)
        assertEquals(30, springLocal.minute)

        // Fall-back night in America/New_York: 2026-11-01 02:00 falls back to 01:00 EST.
        val completedBeforeFallBack = localMillis(2026, 11, 1, 0, 30, newYork) // 04:30 UTC
        val nextDueFall = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedBeforeFallBack,
            intervalValue = 4,
            intervalUnit = IntervalUnit.HOURS,
            timeZone = newYork,
        )!!
        // 4 elapsed hours after 00:30 EDT (04:30 UTC) is 03:30 EST (08:30 UTC).
        assertEquals(4L * 3_600_000L, nextDueFall - completedBeforeFallBack)
        val fallLocal = Instant.fromEpochMilliseconds(nextDueFall).toLocalDateTime(newYork)
        assertEquals(3, fallLocal.hour)
        assertEquals(30, fallLocal.minute)
    }

    @Test
    fun multiDayInterval_acrossDstAndYearBoundary_anchorsToLocalMidnight() {
        // 3-day habit completed late evening Dec 30, 2026 -> due Jan 2, 2027 at 00:00 local.
        val dec30Late = localMillis(2026, 12, 30, 23, 50, newYork)
        val nextDueYearWrap = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = dec30Late,
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            timeZone = newYork,
        )!!
        val yearWrapLocal = Instant.fromEpochMilliseconds(nextDueYearWrap).toLocalDateTime(newYork)
        assertEquals(2027, yearWrapLocal.year)
        assertEquals(1, yearWrapLocal.monthNumber)
        assertEquals(2, yearWrapLocal.dayOfMonth)
        assertEquals(0, yearWrapLocal.hour)
        assertEquals(0, yearWrapLocal.minute)

        // 1-day habit completed on spring-forward eve (2026-03-07 22:00 EST) -> due 2026-03-08 00:00 EST
        // and next day after 2026-03-08 (23-hour day) -> due 2026-03-09 00:00 EDT.
        val mar8Morning = localMillis(2026, 3, 8, 9, 0, newYork)
        val nextDueAfterSpringDay = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = mar8Morning,
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            timeZone = newYork,
        )!!
        val mar9Midnight = Instant.fromEpochMilliseconds(nextDueAfterSpringDay).toLocalDateTime(newYork)
        assertEquals(2026, mar9Midnight.year)
        assertEquals(3, mar9Midnight.monthNumber)
        assertEquals(9, mar9Midnight.dayOfMonth)
        assertEquals(0, mar9Midnight.hour)
        assertEquals(0, mar9Midnight.minute)
    }

    @Test
    fun prescheduledSlots_acrossMidnightWeekendsAndDstSpringForwardGap_resolveChronologically() {
        // 1) Crossing midnight from Saturday 23:45 to Sunday 00:15.
        val saturdayLate = localMillis(2026, 6, 20, 23, 45, newYork)
        val midnightWrapSlot = HabitScheduler.findNextScheduledSlot(
            referenceMillis = saturdayLate,
            includeExactMatch = false,
            scheduledDays = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            scheduledTimes = listOf(LocalTime(0, 15), LocalTime(23, 45)),
            timeZone = newYork,
        )!!
        val midnightWrapLocal = Instant.fromEpochMilliseconds(midnightWrapSlot).toLocalDateTime(newYork)
        assertEquals(DayOfWeek.SUNDAY, midnightWrapLocal.dayOfWeek)
        assertEquals(LocalTime(0, 15), midnightWrapLocal.time)

        // 2) Weekday-only schedule checked Friday evening wraps over weekend to Monday morning.
        val fridayEvening = localMillis(2026, 6, 19, 21, 0, newYork)
        val weekendWrapSlot = HabitScheduler.findNextScheduledSlot(
            referenceMillis = fridayEvening,
            includeExactMatch = false,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0)),
            timeZone = newYork,
        )!!
        val weekendWrapLocal = Instant.fromEpochMilliseconds(weekendWrapSlot).toLocalDateTime(newYork)
        assertEquals(DayOfWeek.MONDAY, weekendWrapLocal.dayOfWeek)
        assertEquals(22, weekendWrapLocal.dayOfMonth)
        assertEquals(LocalTime(8, 0), weekendWrapLocal.time)

        // 3) DST spring-forward gap on 2026-03-08 (02:00 -> 03:00 EDT in America/New_York):
        // Nonexistent 02:30 maps to 03:30 EDT, while 03:00 maps to 03:00 EDT.
        // The scheduler must pick 03:00 EDT first (chronologically earlier than 03:30 EDT).
        val beforeGap = localMillis(2026, 3, 8, 1, 45, newYork)
        val firstSlotAfterGap = HabitScheduler.findNextScheduledSlot(
            referenceMillis = beforeGap,
            includeExactMatch = false,
            scheduledDays = setOf(DayOfWeek.SUNDAY),
            scheduledTimes = listOf(LocalTime(2, 30), LocalTime(3, 0)),
            timeZone = newYork,
        )!!
        val firstSlotLocal = Instant.fromEpochMilliseconds(firstSlotAfterGap).toLocalDateTime(newYork)
        assertEquals(3, firstSlotLocal.hour)
        assertEquals(0, firstSlotLocal.minute)
    }

    @Test
    fun timeZoneShift_travelingAcrossZones_handlesOverdueDetectionAndBounceBackCleanly() {
        // Daily habit completed on Monday 10:00 in New York -> due Tuesday 00:00 New York (04:00 UTC).
        val completedInNy = localMillis(2026, 6, 15, 10, 0, newYork)
        val dueInNy = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedInNy,
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            timeZone = newYork,
        )!!
        val habit = Habit(
            id = "travel-habit",
            title = "Stretch",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = HabitScheduler.epochDayFor(completedInNy, newYork),
            lastCompletedTimestamp = completedInNy,
            nextDueTimestamp = dueInNy,
            completedCount = 15,
            updatedAt = completedInNy,
        )

        // User flies to Los Angeles; on Wednesday 09:00 PDT the habit is overdue by 2 local days.
        val wednesdayLa = localMillis(2026, 6, 17, 9, 0, losAngeles)
        val laOverdue = HabitRecoveryEngine.assessOverdue(habit, wednesdayLa, losAngeles)
        assertTrue(laOverdue.isOverdue)
        assertEquals(15, habit.completedCount)

        // Reset forward in Los Angeles logs a single MISSED entry and advances due to Thursday 00:00 PDT.
        val resetResult = HabitRecoveryEngine.performBounceBack(
            habit = habit,
            mode = BounceBackMode.RESET_FORWARD,
            nowMillis = wednesdayLa,
            timeZone = losAngeles,
            existingLogs = emptyList(),
            logId = "missed-la-1",
        )
        assertEquals(15, resetResult.updatedHabit.completedCount)
        assertNotNull(resetResult.newLog)
        assertEquals(CompletionStatus.MISSED, resetResult.newLog!!.status)
        val resetDueLa = Instant.fromEpochMilliseconds(resetResult.updatedHabit.nextDueTimestamp!!)
            .toLocalDateTime(losAngeles)
        assertEquals(18, resetDueLa.dayOfMonth)
        assertEquals(0, resetDueLa.hour)
        assertFalse(HabitRecoveryEngine.assessOverdue(resetResult.updatedHabit, wednesdayLa, losAngeles).isOverdue)

        // Calling RESET_FORWARD again with the recorded log does not create a duplicate MISSED entry.
        val secondReset = HabitRecoveryEngine.performBounceBack(
            habit = habit,
            mode = BounceBackMode.RESET_FORWARD,
            nowMillis = wednesdayLa,
            timeZone = losAngeles,
            existingLogs = listOf(resetResult.newLog!!),
            logId = "missed-la-dup",
        )
        assertNull(secondReset.newLog)

        // Later, user flies to Tokyo (+16h ahead of LA) and completes late on Friday 08:00 JST.
        val fridayTokyo = localMillis(2026, 6, 19, 8, 0, tokyo)
        assertTrue(HabitRecoveryEngine.assessOverdue(resetResult.updatedHabit, fridayTokyo, tokyo).isOverdue)
        val completeNowTokyo = HabitRecoveryEngine.performBounceBack(
            habit = resetResult.updatedHabit,
            mode = BounceBackMode.COMPLETE_NOW,
            nowMillis = fridayTokyo,
            timeZone = tokyo,
            existingLogs = listOf(resetResult.newLog!!),
            logId = "late-tokyo-1",
        )
        assertEquals(16, completeNowTokyo.updatedHabit.completedCount)
        assertEquals(CompletionStatus.COMPLETED_LATE, completeNowTokyo.newLog?.status)
        val nextDueTokyo = Instant.fromEpochMilliseconds(completeNowTokyo.updatedHabit.nextDueTimestamp!!)
            .toLocalDateTime(tokyo)
        assertEquals(20, nextDueTokyo.dayOfMonth)
        assertEquals(0, nextDueTokyo.hour)
    }
}
