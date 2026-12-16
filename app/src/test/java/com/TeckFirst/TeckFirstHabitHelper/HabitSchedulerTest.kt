package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitScheduler
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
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
 * local-midnight alignment, legacy V0.3 `lastCompletedEpochDay` migration fallbacks,
 * unscheduled habits, and due-status/interval badge formatting.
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
    }
}
