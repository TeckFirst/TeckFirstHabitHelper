package com.TeckFirst.TeckFirstHabitHelper

import com.TeckFirst.TeckFirstHabitHelper.domain.Habit
import com.TeckFirst.TeckFirstHabitHelper.domain.HabitReminderPlanner
import com.TeckFirst.TeckFirstHabitHelper.domain.IntervalUnit
import kotlinx.datetime.DayOfWeek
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
 * Unit tests for [HabitReminderPlanner] verifying deterministic reminder trigger timing,
 * exact-alarm eligibility, disabled/deleted skips, and motivational message resolution.
 */
@OptIn(ExperimentalTime::class)
class HabitReminderPlannerTest {

    private val utc = TimeZone.UTC

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(utc).toEpochMilliseconds()

    @Test
    fun disabledOrDeletedOrUnscheduledHabits_skipReminderScheduling() {
        val now = utcMillis(2026, 6, 15, 7, 0)

        val disabledHabit = Habit(
            id = "h1",
            title = "Daily Walk",
            intervalUnit = IntervalUnit.DAYS,
            isReminderEnabled = false,
        )
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(disabledHabit, now, utc))

        val deletedHabit = Habit(
            id = "h2",
            title = "Archived Habit",
            intervalUnit = IntervalUnit.DAYS,
            isReminderEnabled = true,
            isDeleted = true,
        )
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(deletedHabit, now, utc))

        val unscheduledHabit = Habit(
            id = "h3",
            title = "Ad-hoc Stretch",
            intervalUnit = IntervalUnit.UNSCHEDULED,
            isReminderEnabled = true,
        )
        assertNull(HabitReminderPlanner.calculateNextReminderPlan(unscheduledHabit, now, utc))
    }

    @Test
    fun dailyAndMultiDayHabits_triggerAtDefaultMorningTimeOnDueDay() {
        // Daily habit due today, checked at 7:00 AM -> triggers at 9:00 AM today
        val morningNow = utcMillis(2026, 6, 15, 7, 0)
        val dailyDueToday = Habit(
            id = "daily-1",
            title = "Daily Walk",
            intervalValue = 1,
            intervalUnit = IntervalUnit.DAYS,
            nextDueTimestamp = utcMillis(2026, 6, 15, 0, 0),
            isReminderEnabled = true,
        )

        val todayPlan = HabitReminderPlanner.calculateNextReminderPlan(dailyDueToday, morningNow, utc)
        assertNotNull(todayPlan)
        assertEquals(utcMillis(2026, 6, 15, 9, 0), todayPlan!!.triggerAtMillis)
        assertEquals(2L * 60 * 60 * 1000, todayPlan.delayMillis)
        assertFalse(todayPlan.useExactAlarm)

        // Daily habit completed today (due tomorrow midnight) -> triggers tomorrow at 9:00 AM
        val afterNineNow = utcMillis(2026, 6, 15, 11, 30)
        val dailyCompletedToday = dailyDueToday.copy(
            lastCompletedTimestamp = utcMillis(2026, 6, 15, 8, 30),
            nextDueTimestamp = utcMillis(2026, 6, 16, 0, 0),
        )
        val tomorrowPlan = HabitReminderPlanner.calculateNextReminderPlan(dailyCompletedToday, afterNineNow, utc)
        assertNotNull(tomorrowPlan)
        assertEquals(utcMillis(2026, 6, 16, 9, 0), tomorrowPlan!!.triggerAtMillis)
        assertFalse(tomorrowPlan.useExactAlarm)

        // 3-day habit completed June 15 (due June 18 midnight) -> triggers June 18 at 9:00 AM
        val multiDayHabit = Habit(
            id = "multi-1",
            title = "Strength Training",
            intervalValue = 3,
            intervalUnit = IntervalUnit.DAYS,
            lastCompletedTimestamp = utcMillis(2026, 6, 15, 10, 0),
            nextDueTimestamp = utcMillis(2026, 6, 18, 0, 0),
            isReminderEnabled = true,
        )
        val multiDayPlan = HabitReminderPlanner.calculateNextReminderPlan(multiDayHabit, afterNineNow, utc)
        assertNotNull(multiDayPlan)
        assertEquals(utcMillis(2026, 6, 18, 9, 0), multiDayPlan!!.triggerAtMillis)
        assertFalse(multiDayPlan.useExactAlarm)
    }

    @Test
    fun hourlyHabit_triggersAtExactNextDueTimestamp() {
        val now = utcMillis(2026, 6, 15, 8, 0)
        val dueAtNoon = utcMillis(2026, 6, 15, 12, 0)
        val hourlyHabit = Habit(
            id = "hourly-1",
            title = "Drink Water",
            intervalValue = 4,
            intervalUnit = IntervalUnit.HOURS,
            lastCompletedTimestamp = now,
            nextDueTimestamp = dueAtNoon,
            isReminderEnabled = true,
        )

        val plan = HabitReminderPlanner.calculateNextReminderPlan(hourlyHabit, now, utc)
        assertNotNull(plan)
        assertEquals(dueAtNoon, plan!!.triggerAtMillis)
        assertEquals(4L * 60 * 60 * 1000, plan.delayMillis)
        assertTrue(plan.useExactAlarm)
    }

    @Test
    fun prescheduledHabit_triggersAtExactScheduledSlotAndAdvancesWhenPastSlot() {
        // Monday June 15, 2026 at 10:00 AM; schedule is Mon/Wed/Fri at 8:00 AM and 6:00 PM
        val now = utcMillis(2026, 6, 15, 10, 0)
        val eveningSlot = utcMillis(2026, 6, 15, 18, 0)
        val prescheduledHabit = Habit(
            id = "presched-1",
            title = "Take Vitamins",
            intervalValue = 1,
            intervalUnit = IntervalUnit.PRESCHEDULED,
            scheduledDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            scheduledTimes = listOf(LocalTime(8, 0), LocalTime(18, 0)),
            nextDueTimestamp = eveningSlot,
            isReminderEnabled = true,
        )

        val plan = HabitReminderPlanner.calculateNextReminderPlan(prescheduledHabit, now, utc)
        assertNotNull(plan)
        assertEquals(eveningSlot, plan!!.triggerAtMillis)
        assertEquals(8L * 60 * 60 * 1000, plan.delayMillis)
        assertTrue(plan.useExactAlarm)

        // If the stored slot (8:00 AM) already passed, planner advances to the next upcoming slot (6:00 PM)
        val overduePrescheduled = prescheduledHabit.copy(
            nextDueTimestamp = utcMillis(2026, 6, 15, 8, 0),
        )
        val recoveredPlan = HabitReminderPlanner.calculateNextReminderPlan(overduePrescheduled, now, utc)
        assertNotNull(recoveredPlan)
        assertEquals(eveningSlot, recoveredPlan!!.triggerAtMillis)
        assertTrue(recoveredPlan.useExactAlarm)
    }

    @Test
    fun resolveReminderMessage_prefersCustomMessageAndFallsBackToWarmDefault() {
        val customHabit = Habit(
            id = "msg-1",
            title = "Evening Stretch",
            isReminderEnabled = true,
            customReminderMessage = "  Unwind for 5 minutes — your back will thank you!  ",
        )
        assertEquals(
            "Unwind for 5 minutes — your back will thank you!",
            HabitReminderPlanner.resolveReminderMessage(customHabit),
        )

        val blankCustomHabit = customHabit.copy(customReminderMessage = "   ")
        val defaultMessage = HabitReminderPlanner.resolveReminderMessage(blankCustomHabit)
        assertTrue(defaultMessage.isNotBlank())
        assertTrue(defaultMessage.contains("Evening Stretch"))
    }
}
