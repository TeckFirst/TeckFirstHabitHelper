package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.CompletionStatus
import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.ExperimentalTime

/**
 * Unit tests for [HabitScheduler] covering hourly midnight crossovers, multi-day and daily
 * local-midnight alignment, legacy V0.3 `lastCompletedEpochDay` fallbacks, V0.5 prescheduled
 * same-day/weekend/early-completion slot transitions, and badge/time formatting.
 */
@OptIn(ExperimentalTime::class)
class HabitSchedulerTest {

    // Fixed UTC timezone keeps instant math deterministic regardless of the host machine's locale.
    private val utc = TimeZone.UTC

    @Test
    fun hourlyInterval_crossingMidnight_calculatesNextDueOnFollowingDayAndFormatsBadges() {
        // Monday, June 15, 2026 at 20:00 UTC -> +7 hours = Tuesday, June 16, 2026 at 03:00 UTC
        val completedAt = LocalDateTime(2026, 6, 15, 20, 0).toInstant(utc).toEpochMilliseconds()
        val expectedNextDue = LocalDateTime(2026, 6, 16, 3, 0).toInstant(utc).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedAt,
            intervalValue = 7,
            intervalUnit = IntervalUnit.HOURS,
            timeZone = utc,
        )
        assertEquals(expectedNextDue, nextDue)

        val habit = Habit(
            id = "hourly-1",
            title = "Hydrate",
            intervalValue = 7,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong(),
            lastCompletedTimestamp = completedAt,
            nextDueTimestamp = nextDue,
            completedCount = 1,
            updatedAt = completedAt,
        )

        // Immediately after completion at 20:00 -> Due in 7 hours
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, completedAt, utc))
        assertEquals("Due in 7 hours", HabitScheduler.formatDueStatusBadge(habit, completedAt, utc))

        // At 23:00 (still Day 1) -> Due in 4 hours
        val at2300 = LocalDateTime(2026, 6, 15, 23, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, at2300, utc))
        assertEquals("Due in 4 hours", HabitScheduler.formatDueStatusBadge(habit, at2300, utc))

        // At 01:00 on Day 2 (after midnight, before 03:00) -> still completed for this cycle, Due in 2 hours
        val at0100NextDay = LocalDateTime(2026, 6, 16, 1, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, at0100NextDay, utc))
        assertEquals("Due in 2 hours", HabitScheduler.formatDueStatusBadge(habit, at0100NextDay, utc))

        // At 03:00 on Day 2 (exact due time) -> Due now
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(habit, expectedNextDue, utc))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(habit, expectedNextDue, utc))
    }

    @Test
    fun multiDayInterval_every3Days_calculatesExactNextDueTimestampAndStatusBadges() {
        // Monday, June 15, 2026 at 14:30 UTC -> +3 days = Thursday, June 18, 2026 at 00:00 UTC
        val completedAt = LocalDateTime(2026, 6, 15, 14, 30).toInstant(utc).toEpochMilliseconds()
        val expectedNextDue = LocalDate(2026, 6, 18).atStartOfDayIn(utc).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedAt,
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            timeZone = utc,
        )
        assertEquals(expectedNextDue, nextDue)

        val habit = Habit(
            id = "multiday-1",
            title = "Strength Training",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong(),
            lastCompletedTimestamp = completedAt,
            nextDueTimestamp = nextDue,
            completedCount = 4,
            updatedAt = completedAt,
        )

        // Monday 15:00 -> Next due Thursday
        val mondayAfternoon = LocalDateTime(2026, 6, 15, 15, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, mondayAfternoon, utc))
        assertEquals("Next due Thursday", HabitScheduler.formatDueStatusBadge(habit, mondayAfternoon, utc))

        // Tuesday 10:00 -> Next due Thursday
        val tuesdayMorning = LocalDateTime(2026, 6, 16, 10, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, tuesdayMorning, utc))
        assertEquals("Next due Thursday", HabitScheduler.formatDueStatusBadge(habit, tuesdayMorning, utc))

        // Wednesday 20:00 (4 hours before Thursday 00:00) -> Due in 4 hours
        val wednesdayEvening = LocalDateTime(2026, 6, 17, 20, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, wednesdayEvening, utc))
        assertEquals("Due in 4 hours", HabitScheduler.formatDueStatusBadge(habit, wednesdayEvening, utc))

        // Thursday 00:00 -> Due now
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(habit, expectedNextDue, utc))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(habit, expectedNextDue, utc))
    }

    @Test
    fun dailyInterval_1Day_resetsAtNextLocalMidnight() {
        // Use a non-UTC zone (America/Denver) to confirm day rollovers anchor to local midnight, not UTC midnight.
        val zone = TimeZone.of("America/Denver")
        val completedAt = LocalDateTime(2026, 6, 15, 18, 0).toInstant(zone).toEpochMilliseconds()
        val expectedNextDue = LocalDate(2026, 6, 16).atStartOfDayIn(zone).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = completedAt,
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            timeZone = zone,
        )
        assertEquals(expectedNextDue, nextDue)

        val habit = Habit(
            id = "daily-1",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays().toLong(),
            lastCompletedTimestamp = completedAt,
            nextDueTimestamp = nextDue,
            completedCount = 1,
            updatedAt = completedAt,
        )

        val beforeMidnight = LocalDateTime(2026, 6, 15, 23, 0).toInstant(zone).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, beforeMidnight, zone))
        assertEquals("Due in 1 hour", HabitScheduler.formatDueStatusBadge(habit, beforeMidnight, zone))

        val atMidnight = LocalDate(2026, 6, 16).atStartOfDayIn(zone).toEpochMilliseconds()
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(habit, atMidnight, zone))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(habit, atMidnight, zone))
    }

    @Test
    fun migratedLegacyHabit_withOnlyLastCompletedEpochDay_respectsDailyRollover() {
        // Simulates a V0.3 row right after MIGRATION_1_2, before any V0.4 completion populates timestamp columns.
        val dayOne = LocalDate(2026, 6, 15)
        val migratedHabit = Habit(
            id = "legacy-1",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedEpochDay = dayOne.toEpochDays().toLong(),
            lastCompletedTimestamp = null,
            nextDueTimestamp = null,
            completedCount = 5,
            updatedAt = 1_000L,
        )

        val sameDayNoon = LocalDateTime(2026, 6, 15, 12, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(migratedHabit, sameDayNoon, utc))
        assertEquals("Due in 12 hours", HabitScheduler.formatDueStatusBadge(migratedHabit, sameDayNoon, utc))

        val nextDayMidnight = LocalDate(2026, 6, 16).atStartOfDayIn(utc).toEpochMilliseconds()
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(migratedHabit, nextDayMidnight, utc))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(migratedHabit, nextDayMidnight, utc))
    }

    @Test
    fun createDueTimestampAndUnscheduledBehavior() {
        val nowMillis = LocalDateTime(2026, 6, 15, 9, 0).toInstant(utc).toEpochMilliseconds()

        assertEquals(nowMillis, HabitScheduler.calculateNextDueOnCreate(nowMillis, IntervalUnit.DAYS))
        assertEquals(nowMillis, HabitScheduler.calculateNextDueOnCreate(nowMillis, IntervalUnit.HOURS))
        assertNull(HabitScheduler.calculateNextDueOnCreate(nowMillis, IntervalUnit.UNSCHEDULED))
        assertNull(
            HabitScheduler.calculateNextDueAfterCompletion(
                completedAtMillis = nowMillis,
                intervalValue = 1,
                intervalUnit = IntervalUnit.UNSCHEDULED,
                timeZone = utc,
            ),
        )
    }

    @Test
    fun formatIntervalLabel_returnsHumanFriendlyLabels() {
        assertEquals("Daily", HabitScheduler.formatIntervalLabel(1, IntervalUnit.DAYS))
        assertEquals("Every 3 days", HabitScheduler.formatIntervalLabel(3, IntervalUnit.DAYS))
        assertEquals("Every 1 hour", HabitScheduler.formatIntervalLabel(1, IntervalUnit.HOURS))
        assertEquals("Every 7 hours", HabitScheduler.formatIntervalLabel(7, IntervalUnit.HOURS))
        assertEquals("Unscheduled", HabitScheduler.formatIntervalLabel(1, IntervalUnit.UNSCHEDULED))
        assertEquals(
            "Mon, Wed, Fri • 8:00 AM, 6:00 PM",
            HabitScheduler.formatIntervalLabel(
                intervalValue = 1,
                intervalUnit = IntervalUnit.PRESCHEDULED,
                scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                scheduledTimes = listOf(LocalTime(8, 0), LocalTime(18, 0)),
            ),
        )
        assertEquals(
            "Daily • 8:00 AM, 6:00 PM",
            HabitScheduler.formatIntervalLabel(
                intervalValue = 1,
                intervalUnit = IntervalUnit.PRESCHEDULED,
                scheduledDays = DayOfWeek.entries.toSet(),
                scheduledTimes = listOf(LocalTime(18, 0), LocalTime(8, 0)),
            ),
        )
    }

    // --- V0.5 Prescheduled Windows Tests ---

    @Test
    fun prescheduled_multipleTimesSameDay_checkingOff8AmAdvancesTo6PmSameDay() {
        val mwf = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        val times = listOf(LocalTime(8, 0), LocalTime(18, 0))

        // Monday, June 15, 2026 at 08:05 UTC -> checking off 8:00 AM advances to 6:00 PM same day
        val mon800 = LocalDateTime(2026, 6, 15, 8, 0).toInstant(utc).toEpochMilliseconds()
        val mon805 = LocalDateTime(2026, 6, 15, 8, 5).toInstant(utc).toEpochMilliseconds()
        val mon1800 = LocalDateTime(2026, 6, 15, 18, 0).toInstant(utc).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = mon805,
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            timeZone = utc,
            scheduledDays = mwf,
            scheduledTimes = times,
            currentDueTimestamp = mon800,
        )
        assertEquals(mon1800, nextDue)

        val completedHabit = Habit(
            id = "presched-1",
            title = "Take Vitamins",
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = mwf,
            scheduledTimes = times,
            lastCompletedEpochDay = LocalDate(2026, 6, 15).toEpochDays(),
            lastCompletedTimestamp = mon805,
            nextDueTimestamp = nextDue,
            completedCount = 1,
            updatedAt = mon805,
        )

        // At 08:05 -> current window is completed, badge shows "Due at 6:00 PM"
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(completedHabit, mon805, utc))
        assertEquals("Due at 6:00 PM", HabitScheduler.formatDueStatusBadge(completedHabit, mon805, utc))

        // At 18:00 -> 6:00 PM slot is now due!
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(completedHabit, mon1800, utc))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(completedHabit, mon1800, utc))

        // Checking off 6:00 PM slot on Monday advances to Wednesday at 8:00 AM
        val mon1805 = LocalDateTime(2026, 6, 15, 18, 5).toInstant(utc).toEpochMilliseconds()
        val wed800 = LocalDateTime(2026, 6, 17, 8, 0).toInstant(utc).toEpochMilliseconds()
        val nextAfterEvening = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = mon1805,
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            timeZone = utc,
            scheduledDays = mwf,
            scheduledTimes = times,
            currentDueTimestamp = mon1800,
        )
        assertEquals(wed800, nextAfterEvening)

        val afterEveningHabit = completedHabit.copy(
            lastCompletedTimestamp = mon1805,
            nextDueTimestamp = nextAfterEvening,
            completedCount = 2,
        )
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(afterEveningHabit, mon1805, utc))
        assertEquals("Next: Wed at 8:00 AM", HabitScheduler.formatDueStatusBadge(afterEveningHabit, mon1805, utc))
    }

    @Test
    fun prescheduled_endOfWeekRollover_checkingOffFridaysFinalSlotRollsOverToMondaysEarliestSlot() {
        val mwf = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        val times = listOf(LocalTime(18, 0), LocalTime(8, 0)) // unsorted input handled cleanly

        // Friday, June 19, 2026 at 18:00 UTC -> final slot of the week
        val fri1800 = LocalDateTime(2026, 6, 19, 18, 0).toInstant(utc).toEpochMilliseconds()
        val fri1810 = LocalDateTime(2026, 6, 19, 18, 10).toInstant(utc).toEpochMilliseconds()
        // Rolls over Sat & Sun -> Monday, June 22, 2026 at 08:00 UTC
        val nextMon800 = LocalDateTime(2026, 6, 22, 8, 0).toInstant(utc).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = fri1810,
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            timeZone = utc,
            scheduledDays = mwf,
            scheduledTimes = times,
            currentDueTimestamp = fri1800,
        )
        assertEquals(nextMon800, nextDue)

        val habit = Habit(
            id = "presched-friday",
            title = "Evening Review",
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = mwf,
            scheduledTimes = times,
            lastCompletedEpochDay = LocalDate(2026, 6, 19).toEpochDays(),
            lastCompletedTimestamp = fri1810,
            nextDueTimestamp = nextDue,
            completedCount = 5,
            updatedAt = fri1810,
        )

        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, fri1810, utc))
        assertEquals("Next: Mon at 8:00 AM", HabitScheduler.formatDueStatusBadge(habit, fri1810, utc))

        // On Sunday evening -> still completed, still "Next: Mon at 8:00 AM"
        val sun2000 = LocalDateTime(2026, 6, 21, 20, 0).toInstant(utc).toEpochMilliseconds()
        assertTrue(HabitScheduler.isCompletedForCurrentCycle(habit, sun2000, utc))
        assertEquals("Next: Mon at 8:00 AM", HabitScheduler.formatDueStatusBadge(habit, sun2000, utc))

        // On Monday 08:00 -> becomes Due now!
        assertFalse(HabitScheduler.isCompletedForCurrentCycle(habit, nextMon800, utc))
        assertEquals("Due now", HabitScheduler.formatDueStatusBadge(habit, nextMon800, utc))
    }

    @Test
    fun prescheduled_checkingOffSlightlyEarly_advancesPastCurrentSlot() {
        // Completing 15 minutes before the 8:00 AM slot should skip 8:00 AM and target 6:00 PM instead of re-dueing at 8:00 AM.
        val mwf = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
        val times = listOf(LocalTime(8, 0), LocalTime(18, 0))

        val mon745 = LocalDateTime(2026, 6, 15, 7, 45).toInstant(utc).toEpochMilliseconds()
        val mon800 = LocalDateTime(2026, 6, 15, 8, 0).toInstant(utc).toEpochMilliseconds()
        val mon1800 = LocalDateTime(2026, 6, 15, 18, 0).toInstant(utc).toEpochMilliseconds()

        val nextDue = HabitScheduler.calculateNextDueAfterCompletion(
            completedAtMillis = mon745,
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            timeZone = utc,
            scheduledDays = mwf,
            scheduledTimes = times,
            currentDueTimestamp = mon800,
        )
        assertEquals(mon1800, nextDue)
    }

    @Test
    fun formatLocalTime_formats12HourClockCorrectly() {
        assertEquals("12:00 AM", HabitScheduler.formatLocalTime(LocalTime(0, 0)))
        assertEquals("8:00 AM", HabitScheduler.formatLocalTime(LocalTime(8, 0)))
        assertEquals("12:00 PM", HabitScheduler.formatLocalTime(LocalTime(12, 0)))
        assertEquals("1:05 PM", HabitScheduler.formatLocalTime(LocalTime(13, 5)))
        assertEquals("6:00 PM", HabitScheduler.formatLocalTime(LocalTime(18, 0)))
    }

    // --- V0.6 Completion Status & History Formatting Tests ---

    @Test
    fun determineCompletionStatus_distinguishesOnTimeVsLateRelativeToScheduledDueTimestamp() {
        val dueAt800 = LocalDateTime(2026, 6, 15, 8, 0).toInstant(utc).toEpochMilliseconds()
        val at755 = LocalDateTime(2026, 6, 15, 7, 55).toInstant(utc).toEpochMilliseconds()
        val at805 = LocalDateTime(2026, 6, 15, 8, 5).toInstant(utc).toEpochMilliseconds()

        // Prescheduled and hourly habits treat scheduledDueTimestamp as the exact on-time boundary.
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(dueAt800, at755, IntervalUnit.PRESCHEDULED, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(dueAt800, dueAt800, IntervalUnit.PRESCHEDULED, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_LATE,
            HabitScheduler.determineCompletionStatus(dueAt800, at805, IntervalUnit.PRESCHEDULED, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(dueAt800, dueAt800, IntervalUnit.HOURS, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_LATE,
            HabitScheduler.determineCompletionStatus(dueAt800, at805, IntervalUnit.HOURS, utc),
        )

        // Day-cadence habits stay on time throughout the entire due local calendar day, turning late on the next day.
        val dueDayStart = LocalDate(2026, 6, 15).atStartOfDayIn(utc).toEpochMilliseconds()
        val sameDayEvening = LocalDateTime(2026, 6, 15, 22, 30).toInstant(utc).toEpochMilliseconds()
        val nextDayMorning = LocalDateTime(2026, 6, 16, 9, 0).toInstant(utc).toEpochMilliseconds()
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(dueDayStart, sameDayEvening, IntervalUnit.DAYS, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_LATE,
            HabitScheduler.determineCompletionStatus(dueDayStart, nextDayMorning, IntervalUnit.DAYS, utc),
        )

        // Null due timestamp or unscheduled habits always classify completions as on time.
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(null, at805, IntervalUnit.DAYS, utc),
        )
        assertEquals(
            CompletionStatus.COMPLETED_ON_TIME,
            HabitScheduler.determineCompletionStatus(dueAt800, at805, IntervalUnit.UNSCHEDULED, utc),
        )
    }

    @Test
    fun formatLogTimestamp_rendersReadableLocalDateAndTime() {
        val millis = LocalDateTime(2026, 6, 15, 18, 5).toInstant(utc).toEpochMilliseconds()
        assertEquals("Jun 15, 2026 • 6:05 PM", HabitScheduler.formatLogTimestamp(millis, utc))
    }
}
